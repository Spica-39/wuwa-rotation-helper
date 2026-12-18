package com.wuwa.vision.engine;

import com.wuwa.vision.capture.CaptureRegion;
import com.wuwa.vision.capture.ScreenCapture;
import com.wuwa.vision.asset.AssetResourceService;
import com.wuwa.vision.config.RegionConfigService;
import com.wuwa.vision.config.WuwaVisionProperties;
import com.wuwa.vision.engine.model.CharacterFormation;
import com.wuwa.vision.engine.model.FormationCheckResult;
import com.wuwa.vision.engine.model.FormationCheckResult.CharacterPosition;
import com.wuwa.vision.recognition.ImageMatcher;
import com.wuwa.vision.recognition.enums.MatchStrategy;
import com.wuwa.vision.recognition.model.MatchResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 编队检查服务。
 *
 * <p>在轴执行前，通过视觉识别屏幕上的角色头像来验证编队是否正确：
 * <ol>
 *   <li>截取 {@link CaptureRegion#CHAR_SWITCH} 区域（屏幕右侧竖排头像）</li>
 *   <li>用本地头像模板匹配，确定每个角色的位置</li>
 *   <li>按 Y 坐标从上到下排序，得到编队顺序</li>
 *   <li>检测白色切换按钮，判断当前出战角色</li>
 * </ol>
 *
 * <h3>出战角色检测原理</h3>
 * <p>非出战角色的头像旁边有白色数字切换按钮（1/2/3），
 * 出战角色没有。通过向左和向上扩展匹配区域，检测其中白色像素占比，
 * 占比低的就是当前出战角色。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FormationCheckService {

    private final ImageMatcher matcher;
    
    private final ScreenCapture capture;
    
    private final RegionConfigService regionSettings;
    
    private final WuwaVisionProperties props;

    private final AssetResourceService assetResourceService;

    private static final String TEMPLATE_DIR = "templates/";

    /**
     * 白色像素 RGB 各通道下界（三通道都 >= 此值才算白色）
     */
    public static final int WHITE_THRESHOLD = 240;

    /**
     * 白色切换按钮判定比例 —— 白色像素占比低于此值认为是出战角色
     * todo 如果等待入场，判断有误需要再次降低阈值
     */
    public static final double ACTIVE_WHITE_RATIO = 0.12;

    /**
     * 执行编队检查。
     *
     * @param formation 编队信息
     * @return 检查结果（passed=true 表示编队正确）
     */
    public FormationCheckResult check(List<CharacterFormation> formation) {
        if (formation == null || formation.isEmpty()) {
            FormationCheckResult result = new FormationCheckResult();
            result.setPassed(true);
            result.setMessage("未定义编队，跳过检查");
            return result;
        }

        // 1. 截取 CHAR_SWITCH 区域
        Dimension screenSize = capture.getScreenSize();
        Rectangle switchBounds = regionSettings.resolve(CaptureRegion.CHAR_SWITCH, screenSize);
        BufferedImage switchImage = capture.capture(switchBounds);

        if (switchImage == null) {
            FormationCheckResult result = new FormationCheckResult();
            result.setPassed(false);
            result.setMessage("截取屏幕失败");
            return result;
        }

        log.debug("编队检查：截取 CHAR_SWITCH 区域 {}x{} at ({},{})",
                switchBounds.width, switchBounds.height, switchBounds.x, switchBounds.y);

        // 调试：保存 switchImage 到 debug-output，方便离线测试匹配
        // TODO DELETE
//        saveSwitchImageForDebug(switchImage);

        return checkWithImage(formation, switchImage);
    }

    /**
     * 调试用：把 CHAR_SWITCH 截图保存到 debug-output/formation-switch.png。
     * <p>固定文件名（每次覆盖），方便反复用 /api/debug/test-match 测试。
     */
    private void saveSwitchImageForDebug(BufferedImage switchImage) {
        try {
            File dir = new File("debug-output");
            dir.mkdirs();
            File file = new File(dir, "formation-switch.png");
            ImageIO.write(switchImage, "png", file);
            log.info("调试：switchImage 已保存到 {}", file.getAbsolutePath());
        } catch (Exception e) {
            log.warn("调试：switchImage 保存失败", e);
        }
    }

    /**
     * 使用图片执行编队检查。
     *
     * @param formation   编队信息
     * @param switchImage CHAR_SWITCH 区域的截图（BufferedImage）
     * @return 检查结果（passed=true 表示编队正确）
     */
    public FormationCheckResult checkWithImage(List<CharacterFormation> formation, BufferedImage switchImage) {
        FormationCheckResult result = new FormationCheckResult();

        if (formation == null || formation.isEmpty()) {
            result.setPassed(true);
            result.setMessage("未定义编队，跳过检查");
            return result;
        }

        if (switchImage == null) {
            result.setPassed(false);
            result.setMessage("输入图片为空");
            return result;
        }

        // 检查是否有重复的头像模板
        long distinctCount = formation.stream()
                .map(CharacterFormation::getPortrait)
                .filter(p -> p != null && !p.isEmpty())
                .distinct()
                .count();
        long totalCount = formation.stream()
                .map(CharacterFormation::getPortrait)
                .filter(p -> p != null && !p.isEmpty())
                .count();
        if (distinctCount < totalCount) {
            result.setPassed(false);
            result.setMessage("编队中存在重复的头像模板（" + totalCount + " 个中有 " + distinctCount + " 个唯一）");
            log.warn("编队检查失败：重复头像模板, distinct={} total={}", distinctCount, totalCount);
            return result;
        }

        log.debug("编队检查（本地图片）：图片尺寸 {}x{}", switchImage.getWidth(), switchImage.getHeight());

        // 2. 按 formation 顺序逐个匹配头像
        List<CharacterPosition> positions = new ArrayList<>();
        int order = 0;

        for (CharacterFormation cf : formation) {
            order++;
            String portrait = cf.getPortrait();
            String charName = cf.getCharacterName();

            if (portrait == null || portrait.isEmpty()) {
                // 未指定模板，记录空位
                positions.add(new CharacterPosition(order, charName, portrait, -1, -1, 0, 0, false));
                log.warn("角色 {} 未指定头像模板，跳过", charName);
                continue;
            }

            String templatePath = TEMPLATE_DIR + portrait;
            String maskPath = maskResource(cf.getPortraitMask());
            if (maskPath == null) {
                log.warn("角色 {} 未配置 portraitMask，COLOR_MASK 匹配将缺少蒙版", charName);
            }
            // 模板 BGR 图与 mask 均从文件直接读取，不再从原图 alpha 计算
            // 头像匹配固定用 color-mask 组的多尺度范围
            MatchResult matchResult = matcher.match(switchImage, templatePath, maskPath,
                    true, props.getMatch().getMultiScale().getColorMask(),
                    MatchStrategy.COLOR_MASK.name(), null);

            if (matchResult == null || !matchResult.isMatch(matcher.thresholdFor(MatchStrategy.COLOR_MASK.name()))) {
                // 未匹配到，仍保留记录（position 填 -1，size 填模板原始尺寸）
                int[] templateSize = loadTemplateSize(templatePath);
                positions.add(new CharacterPosition(order, charName, portrait,
                        -1, -1, templateSize[0], templateSize[1], false));
                log.debug("角色 {} 头像 {} 未匹配到，保留原始模板尺寸 {}x{}",
                        charName, portrait, templateSize[0], templateSize[1]);
                continue;
            }

            // 匹配成功，计算缩放后尺寸
            int[] templateSize = loadTemplateSize(templatePath);
            int scaledW = (int) (templateSize[0] * matchResult.getScale());
            int scaledH = (int) (templateSize[1] * matchResult.getScale());

            log.debug("匹配到角色 {} @ ({},{}) 置信度={} 缩放={} 模板尺寸={}x{}",
                    charName, matchResult.getX(), matchResult.getY(),
                    String.format("%.3f", matchResult.getConfidence()),
                    String.format("%.2f", matchResult.getScale()),
                    scaledW, scaledH);

            positions.add(new CharacterPosition(order, charName, portrait,
                    matchResult.getX(), matchResult.getY(), scaledW, scaledH, false));
        }

        result.setDetectedCharacters(positions);

        // 3. 检查匹配结果
        if (positions.isEmpty()) {
            result.setPassed(false);
            result.setMessage("未检测到任何角色头像");
            log.warn("编队检查失败：未检测到任何角色头像");
            return result;
        }

        // 统计匹配成功的数量
        long matchedCount = positions.stream()
                .filter(p -> p.getPositionX() >= 0)
                .count();
        if (matchedCount == 0) {
            result.setPassed(false);
            result.setMessage("所有角色头像均未匹配到");
            log.warn("编队检查失败：所有角色头像均未匹配到");
            return result;
        }

        // 4. 检测出战角色（白色切换按钮检测）—— 仅对匹配成功的角色检测
        detectActiveCharacter(switchImage, positions);

        // 4.1 将出战角色名回写到 result
        positions.stream()
                .filter(CharacterPosition::isActive)
                .findFirst()
                .ifPresent(p -> {
                    result.setActiveCharacterName(p.getCharacterName());
                    log.info("回写出战角色名到 result: {}", p.getCharacterName());
                });
        log.debug("activeCharacterName={}, positions active states={}",
                result.getActiveCharacterName(),
                positions.stream().map(p -> p.getOrder() + ":" + p.isActive()).collect(Collectors.joining(", ")));

        // 5. 构建结果
        result.setPassed(matchedCount == formation.size());
        StringBuilder msg = new StringBuilder();
        msg.append("检测到 ").append(matchedCount).append("/").append(formation.size()).append(" 个角色 [");
        for (int i = 0; i < positions.size(); i++) {
            if (i > 0) msg.append(", ");
            CharacterPosition p = positions.get(i);
            if (p.getPositionX() >= 0) {
                msg.append(p.getOrder()).append(":").append(p.getCharacterName());
                if (p.isActive()) msg.append("(出战)");
            } else {
                msg.append(p.getOrder()).append(":").append(p.getCharacterName()).append("(未匹配)");
            }
        }
        msg.append("]");
        String activeName = result.getActiveCharacterName();
        if (activeName != null) {
            msg.append("，当前出战: ").append(activeName);
        }
        result.setMessage(msg.toString());
        log.info("编队检查{}：{}", result.isPassed() ? "通过" : "未完全匹配", result.getMessage());

        return result;
    }

    /**
     * 检测当前出战角色。
     *
     * <p>对每个匹配到的头像，向左和向上扩展裁切区域，
     * 检测是否存在白色切换按钮。白色像素占比低的角色就是当前出战角色。
     *
     * @param switchImage CHAR_SWITCH 区域截图
     * @param positions   匹配到的角色位置列表
     */
    private void detectActiveCharacter(BufferedImage switchImage, List<CharacterPosition> positions) {
        for (CharacterPosition pos : positions) {
            // 跳过未匹配的角色（positionX = -1）
            if (pos.getPositionX() < 0) {
                log.debug("角色 {} 未匹配，跳过出战检测", pos.getCharacterName());
                continue;
            }

            double whiteRatio = calculateWhiteRatio(switchImage, pos);
            log.debug("角色 {} 白色像素占比: {}",
                    pos.getCharacterName(), String.format("%.1f%%", whiteRatio * 100));

            if (whiteRatio < ACTIVE_WHITE_RATIO) {
                pos.setActive(true);
                log.info("当前出战角色: {} (白色占比 {})",
                        pos.getCharacterName(), String.format("%.1f%%", whiteRatio * 100));
                return;
            }
        }
        log.warn("未能确定当前出战角色（所有匹配角色白色占比均 >= {}）", ACTIVE_WHITE_RATIO);
    }

    /**
     * 计算头像左侧扩展区域的白色像素占比。
     *
     * <p>向左扩 {@code width * 0.3}，向上扩 {@code height * 0.2}，
     * 裁切该区域后计算白色像素比例。
     *
     * @param image 截图
     * @param pos   角色位置信息
     * @return 白色像素占比 (0.0~1.0)
     */
    private double calculateWhiteRatio(BufferedImage image, CharacterPosition pos) {
        return calculateSwitchWhiteRatio(image, pos.getPositionX(), pos.getPositionY(),
                pos.getWidth(), pos.getHeight());
    }

    /**
     * 计算头像左侧扩展区域的白色像素占比（静态工具方法，供外部复用）。
     *
     * <p>向左扩 {@code width * 0.3}，向上扩 {@code height * 0.2}，
     * 裁切该区域后计算白色像素比例。白色像素占比低表示该位置是当前出战角色
     * （因为出战角色旁边没有白色切换按钮）。
     *
     * @param image  截图（CHAR_SWITCH 区域）
     * @param matchX 匹配到的头像 X 坐标
     * @param matchY 匹配到的头像 Y 坐标
     * @param width  头像模板的缩放后宽度
     * @param height 头像模板的缩放后高度
     * @return 白色像素占比 (0.0~1.0)
     */
    public static double calculateSwitchWhiteRatio(BufferedImage image,
                                                   int matchX, int matchY,
                                                   int width, int height) {
        int expandLeft = (int) (width * 0.3);
        int expandUp = (int) (height * 0.2);

        int cropX = Math.max(0, matchX - expandLeft);
        int cropY = Math.max(0, matchY - expandUp);
        int cropW = Math.min(expandLeft, image.getWidth() - cropX);
        int cropH = Math.min(height + expandUp, image.getHeight() - cropY);

        if (cropW <= 0 || cropH <= 0) {
            return 0.0;
        }

        BufferedImage cropped = image.getSubimage(cropX, cropY, cropW, cropH);
        return countWhitePixels(cropped);
    }

    /**
     * 统计图像中的白色像素占比。
     *
     * <p>白色定义：BGR 三通道均 >= {@link #WHITE_THRESHOLD}。
     *
     * @param image 输入图像
     * @return 白色像素占比 (0.0~1.0)
     */
    private static double countWhitePixels(BufferedImage image) {
        int w = image.getWidth();
        int h = image.getHeight();
        int total = w * h;
        if (total == 0) return 0.0;

        int whiteCount = 0;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int rgb = image.getRGB(x, y);
                int r = (rgb >> 16) & 0xFF;
                int g = (rgb >> 8) & 0xFF;
                int b = rgb & 0xFF;
                if (r >= WHITE_THRESHOLD && g >= WHITE_THRESHOLD && b >= WHITE_THRESHOLD) {
                    whiteCount++;
                }
            }
        }
        return (double) whiteCount / total;
    }

    /**
     * mask 文件名 → templates/ 下资源路径。
     * <p>null / 空保持 null（未配置 mask 时），由匹配器按无蒙版处理。
     */
    private String maskResource(String mask) {
        return (mask == null || mask.isEmpty()) ? null : TEMPLATE_DIR + mask;
    }

    /**
     * 加载模板 BGR 图片获取尺寸。
     *
     * <p>打包版的 templates/ 是程序目录下的外部资源，不在 jar 的 classpath 中；
     * 必须与 {@link #checkWithImage} 的模板匹配使用同一套资源查找顺序，
     * 否则这里在 dist 下恒返回 [0, 0]，导致模板尺寸和出战角色检测出错。
     *
     * @param templatePath 模板 BGR 图路径（{@code templates/xxx} 或 classpath 相对路径）
     * @return [width, height]，加载失败返回 [0, 0]
     */
    private int[] loadTemplateSize(String templatePath) {
        if (templatePath == null || templatePath.trim().isEmpty()) {
            return new int[]{0, 0};
        }
        // 显式绝对路径直接读文件，避免把带盘符的路径交给 fat jar 的类加载器
        File templateFile = new File(templatePath);
        if (templateFile.isAbsolute()) {
            try {
                BufferedImage img = ImageIO.read(templateFile);
                if (img != null) {
                    return new int[]{img.getWidth(), img.getHeight()};
                }
            } catch (IOException e) {
                log.warn("加载模板尺寸失败: {}", templatePath, e);
            }
            log.warn("模板文件不存在或无法解码: {}", templatePath);
            return new int[]{0, 0};
        }
        // AssetResourceService 与匹配器一致：先程序目录 templates/，再 classpath；
        // 只传入相对资源名，不再用 classloader 直接查可能以 templates/ 开头的外部文件路径。
        String relativePath = templatePath.replace('\\', '/');
        while (relativePath.startsWith("/")) {
            relativePath = relativePath.substring(1);
        }
        if (relativePath.startsWith(TEMPLATE_DIR)) {
            relativePath = relativePath.substring(TEMPLATE_DIR.length());
        }
        try (InputStream is = assetResourceService.openAsset(relativePath)) {
            BufferedImage img = ImageIO.read(is);
            if (img != null) {
                return new int[]{img.getWidth(), img.getHeight()};
            }
            log.warn("模板文件无法解码: {}", templatePath);
        } catch (Exception e) {
            log.warn("加载模板尺寸失败: {}", templatePath, e);
        }
        return new int[]{0, 0};
    }
}
