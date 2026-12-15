package com.wuwa.vision.asset;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wuwa.vision.asset.enums.AssetKind;
import com.wuwa.vision.asset.model.CharacterMeta;
import com.wuwa.vision.asset.model.ImageAssetMeta;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Service;

import javax.annotation.PostConstruct;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 静态资源管理服务——角色档案与模板图片的加载、索引、解析。
 *
 * <p>资源布局约定（资源根目录 = templates/）：
 * <pre>
 *   templates/
 *     characters/
 *       jinxi/
 *         Jinxi.json             ← 角色档案（图片映射信息都在这里，文件名 = 角色 enName，任意 *.json 都会加载）
 *         jinxi_head.png        ← 原文件（originFilePath）
 *         jinxi_head_BGR.png    ← 头像处理图（bgrFilePath）
 *         jinxi_head_mask.png   ← 蒙版（maskFilePath）
 *         skillIcon/
 *           jinxi_e_ready_white.png
 *           ...
 *     monster/
 *       monster.json            ← 声骸档案（顶层数组，每项一张声骸图）
 *       MstSkil_xxx.png         ← 原文件
 *       MstSkil_xxx_white.png   ← 处理图（bgrFilePath）
 *       MstSkil_xxx_mask.png    ← 蒙版（maskFilePath）
 * </pre>
 *
 * <p>档案中的 {@code bgrFilePath} / {@code maskFilePath} / {@code originFilePath} 均为相对资源根目录的路径，
 * 如 {@code characters/jinxi/jinxi_head.png}；{@code bgrFilePath} 指匹配用的处理图
 * （技能 {@code *_white.png}、头像 {@code *_BGR.png}），{@code originFilePath} 指展示用的原文件。
 * 旧档案里的 {@code file} / {@code maskFile} 由 {@code @JsonAlias} 兼容读入。
 *
 * <p>资源查找顺序：<b>外部目录优先</b>（{user.dir}/templates/，桌面打包后
 * 用户可直接增改），找不到再回退 classpath（开发期直接读 src/main/resources）。
 * 同一角色 id 外部档案覆盖 classpath 档案。
 */
@Slf4j
@Service
public class AssetResourceService {

    /**
     * classpath / 外部目录下的资源根目录名
     */
    public static final String TEMPLATES_DIR = "templates";

    /**
     * 角色档案子目录
     */
    private static final String CHARACTERS_DIR = "characters";

    /**
     * 角色档案文件后缀：每个角色目录下的任意 *.json（如 Character.json / Taoqi.json）
     */
    private static final String META_FILE_SUFFIX = ".json";

    /**
     * 声骸档案路径（相对资源根目录 templates/，顶层数组格式）
     */
    private static final String ECHO_META_PATH = "echoes/echoes.json";

    /**
     * 宽松解析：忽略未知字段，便于档案格式向前演进
     */
    private final ObjectMapper jsonMapper = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    /**
     * 角色索引：characterId → 档案
     */
    private final Map<String, CharacterMeta> characters = new LinkedHashMap<>();

    /**
     * 图片资源索引：assetId → 档案（全角色范围唯一）
     */
    private final Map<String, ImageAssetMeta> assetsById = new LinkedHashMap<>();

    /**
     * 声骸档案（monster/monster.json，保持文件内顺序）
     */
    private final List<ImageAssetMeta> echoes = new ArrayList<>();

    @PostConstruct
    public void init() {
        reload();
        log.info("AssetResourceService 就绪：{} 个角色，{} 个图片资源，{} 个声骸",
                characters.size(), assetsById.size(), echoes.size());
        for (String problem : validate()) {
            log.warn("资源校验: {}", problem);
        }
    }

    // ── 公开 API ────────────────────────────────────

    /**
     * 列出全部角色档案
     */
    public List<CharacterMeta> listCharacters() {
        return new ArrayList<>(characters.values());
    }

    /**
     * 根据角色 id 获取档案
     */
    public CharacterMeta getCharacter(String characterId) {
        return characters.get(characterId);
    }

    /**
     * 列出某角色的全部图片资源
     */
    public List<ImageAssetMeta> listAssets(String characterId) {
        CharacterMeta character = characters.get(characterId);
        return character == null ? new ArrayList<>() : new ArrayList<>(character.getAssets());
    }

    /**
     * 按资源类型筛选全部图片资源（跨角色）
     */
    public List<ImageAssetMeta> listAssetsByKind(AssetKind kind) {
        return assetsById.values().stream()
                .filter(asset -> asset.getKind() == kind)
                .collect(Collectors.toList());
    }

    /**
     * 根据图片资源 id 查档案
     */
    public ImageAssetMeta findAsset(String assetId) {
        return assetsById.get(assetId);
    }

    /**
     * 列出全部声骸档案（monster/monster.json，保持文件内顺序）
     */
    public List<ImageAssetMeta> listEchoes() {
        return new ArrayList<>(echoes);
    }

    /**
     * 打开图片文件流（先找外部目录，再回退 classpath）。
     *
     * @param relativePath 相对资源根目录的路径，如 characters/jinxi/jinxi_head.png
     */
    public InputStream openAsset(String relativePath) throws IOException {
        Path external = resolveExternalPath(relativePath);
        if (external != null) {
            return Files.newInputStream(external);
        }
        InputStream is = getClass().getClassLoader()
                .getResourceAsStream(TEMPLATES_DIR + "/" + relativePath);
        if (is == null) {
            throw new IOException("资源文件不存在: " + relativePath);
        }
        return is;
    }

    /**
     * 打开图片资源的处理图文件流（{@code bgrFilePath}，即 _white / _BGR，匹配用的那张）
     */
    public InputStream openAssetFile(ImageAssetMeta asset) throws IOException {
        return openAsset(asset.getBgrFilePath());
    }

    /**
     * 打开图片资源的蒙版文件流；未配置蒙版返回 null
     */
    public InputStream openMaskFile(ImageAssetMeta asset) throws IOException {
        return asset.getMaskFilePath() == null ? null : openAsset(asset.getMaskFilePath());
    }

    /**
     * 解析外部目录中的实际文件路径。
     *
     * @return {user.dir}/templates/ 下存在的文件；不存在返回 null
     * （classpath 内的资源在打包后无法给出文件路径，请用 {@link #openAsset}）
     */
    public Path resolveExternalPath(String relativePath) {
        Path path = Paths.get(System.getProperty("user.dir"), TEMPLATES_DIR, relativePath);
        return Files.isRegularFile(path) ? path : null;
    }

    /**
     * 校验全部资源档案，返回问题清单（空清单 = 全部正常）。
     * 检查项：必填字段缺失、图片/蒙版文件不存在。
     */
    public List<String> validate() {
        List<String> problems = new ArrayList<>();
        for (CharacterMeta character : characters.values()) {
            if (isBlank(character.getId())) {
                problems.add("角色档案缺少 id");
                continue;
            }
            for (ImageAssetMeta asset : character.getAssets()) {
                validateAsset(character.getId() + " / " + asset.getId(), asset,
                        character.getId() + " 存在缺少 id 的图片资源", problems);
            }
        }
        for (ImageAssetMeta echo : echoes) {
            validateAsset("声骸 " + echo.getId(), echo,
                    "声骸档案存在缺少 id 的资源", problems);
        }
        return problems;
    }

    /**
     * 校验单张图片资源：id / kind / 图片 / 蒙版 / 原文件是否存在
     */
    private void validateAsset(String label, ImageAssetMeta asset,
                               String missingIdProblem, List<String> problems) {
        if (isBlank(asset.getId())) {
            problems.add(missingIdProblem);
        }
        if (asset.getKind() == null) {
            problems.add(label + " 缺少或无效的 kind");
        }
        if (isBlank(asset.getBgrFilePath())) {
            problems.add(label + " 缺少 bgrFilePath");
        } else if (!resourceExists(asset.getBgrFilePath())) {
            problems.add(label + " 图片文件不存在: " + asset.getBgrFilePath());
        }
        if (asset.getMaskFilePath() != null && !resourceExists(asset.getMaskFilePath())) {
            problems.add(label + " 蒙版文件不存在: " + asset.getMaskFilePath());
        }
        if (asset.getOriginFilePath() != null && !resourceExists(asset.getOriginFilePath())) {
            problems.add(label + " 原文件不存在: " + asset.getOriginFilePath());
        }
    }

    /**
     * 重新加载全部角色档案（外部修改后手动刷新）
     */
    public void reload() {
        characters.clear();
        assetsById.clear();
        // 先扫 classpath，再扫外部目录——外部同 id 覆盖，实现"用户增改无需改包"
        scanClasspath();
        scanExternal();
        loadEchoes();
    }

    /**
     * 加载声骸档案 {@code monster/monster.json}（顶层数组格式）。
     *
     * <p>与角色档案一样外部目录优先：classpath 与 {user.dir}/templates/ 两份都读，
     * 同 id 外部覆盖 classpath，保持文件内顺序。</p>
     */
    private void loadEchoes() {
        echoes.clear();
        Map<String, ImageAssetMeta> byId = new LinkedHashMap<>();
        // classpath 先入，外部同 id 覆盖
        try (InputStream is = getClass().getClassLoader()
                .getResourceAsStream(TEMPLATES_DIR + "/" + ECHO_META_PATH)) {
            if (is != null) {
                registerEchoes(is, "classpath:" + ECHO_META_PATH, byId);
            }
        } catch (IOException e) {
            log.warn("读取声骸档案失败: classpath:{}", ECHO_META_PATH, e);
        }
        Path external = Paths.get(System.getProperty("user.dir"), TEMPLATES_DIR, ECHO_META_PATH);
        if (Files.isRegularFile(external)) {
            try (InputStream is = Files.newInputStream(external)) {
                registerEchoes(is, external.toString(), byId);
            } catch (IOException e) {
                log.warn("读取声骸档案失败: {}", external, e);
            }
        }
        echoes.addAll(byId.values());
        log.debug("加载声骸档案: {} 个", echoes.size());
    }

    /**
     * 解析一份声骸档案数组并入索引（同 id 后到覆盖先到）
     */
    private void registerEchoes(InputStream is, String source, Map<String, ImageAssetMeta> byId) throws IOException {
        ImageAssetMeta[] list = jsonMapper.readValue(is, ImageAssetMeta[].class);
        for (ImageAssetMeta echo : list) {
            if (isBlank(echo.getId())) {
                log.warn("声骸档案缺少 id，跳过: {}", source);
                continue;
            }
            byId.put(echo.getId(), echo);
        }
    }

    // ── 扫描 ────────────────────────────────────────

    /**
     * 扫描 classpath 上的 templates/characters/&lt;id&gt;/*.json
     */
    private void scanClasspath() {
        try {
            Resource[] resources = new PathMatchingResourcePatternResolver()
                    .getResources("classpath*:" + TEMPLATES_DIR + "/" + CHARACTERS_DIR + "/*/*" + META_FILE_SUFFIX);
            for (Resource resource : resources) {
                try (InputStream is = resource.getInputStream()) {
                    register(is, "classpath:" + resource.getFilename());
                } catch (IOException e) {
                    log.warn("读取角色档案失败: {}", resource, e);
                }
            }
        } catch (IOException e) {
            log.debug("classpath 未发现角色档案", e);
        }
    }

    /**
     * 扫描外部目录 {user.dir}/templates/characters/&lt;id&gt;/*.json
     */
    private void scanExternal() {
        Path charactersRoot = Paths.get(System.getProperty("user.dir"), TEMPLATES_DIR, CHARACTERS_DIR);
        if (!Files.isDirectory(charactersRoot)) {
            return;
        }
        try (java.util.stream.Stream<Path> dirs = Files.list(charactersRoot)) {
            for (Path dir : dirs.filter(Files::isDirectory).collect(Collectors.toList())) {
                try (java.util.stream.Stream<Path> files = Files.list(dir)) {
                    files.filter(Files::isRegularFile)
                            .filter(this::isMetaFile)
                            .sorted()
                            .forEach(this::loadExternalMeta);
                }
            }
        } catch (IOException e) {
            log.warn("扫描外部角色目录失败: {}", charactersRoot, e);
        }
    }

    /**
     * 是否角色档案文件（*.json，大小写不敏感）
     */
    private boolean isMetaFile(Path file) {
        return file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(META_FILE_SUFFIX);
    }

    private void loadExternalMeta(Path metaFile) {
        try (InputStream is = Files.newInputStream(metaFile)) {
            register(is, metaFile.toString());
        } catch (IOException e) {
            log.warn("解析角色档案失败: {}", metaFile, e);
        }
    }

    // ── 内部 ────────────────────────────────────────

    /**
     * 解析一份角色档案并登记索引（同 id 后到覆盖先到，外部档案因此压过 classpath）
     */
    private void register(InputStream is, String source) throws IOException {
        CharacterMeta character = jsonMapper.readValue(is, CharacterMeta.class);
        if (isBlank(character.getId()) || isBlank(character.getNameCn())) {
            log.warn("角色档案缺少 id/nameCn，跳过: {}", source);
            return;
        }
        for (ImageAssetMeta asset : character.getAssets()) {
            asset.setCharacterId(character.getId());
            if (isBlank(asset.getId())) {
                continue;
            }
            ImageAssetMeta previous = assetsById.put(asset.getId(), asset);
            if (previous != null && previous != asset) {
                log.warn("图片资源 id 重复: {}（{} 覆盖 {}）",
                        asset.getId(), character.getId(), previous.getCharacterId());
            }
        }
        characters.put(character.getId(), character);
        log.debug("加载角色档案: {} ({})", character.getNameCn(), source);
    }

    /**
     * 相对路径对应的资源是否存在（外部目录或 classpath）
     */
    private boolean resourceExists(String relativePath) {
        return resolveExternalPath(relativePath) != null
                || getClass().getClassLoader().getResource(TEMPLATES_DIR + "/" + relativePath) != null;
    }

    private static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }
}
