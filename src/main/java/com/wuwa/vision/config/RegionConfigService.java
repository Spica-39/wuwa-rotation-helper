package com.wuwa.vision.config;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.wuwa.vision.capture.CaptureRegion;
import com.wuwa.vision.capture.ScreenCapture;
import com.wuwa.vision.config.model.RegionConfigInfo;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import javax.annotation.PostConstruct;
import java.awt.*;
import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/**
 * 截取区域配置（{@code config/capture-regions.json}）读写与解析服务。
 *
 * <h3>生命周期</h3>
 * <ol>
 *   <li><b>启动</b>：文件不存在（或空白）→ 调 {@link CaptureRegion} 枚举方法
 *       按当前屏幕算出各区域矩形，换算成比例写入文件；已存在 → 跳过生成</li>
 *   <li><b>运行</b>：文件里<b>有</b>的区域节直接作为截屏条件；
 *       <b>没有</b>的区域回退枚举计算。删除某节 = 恢复自动</li>
 * </ol>
 *
 * <p>x/y/w/h 一律为 0~1 屏幕比例。线程模型：读方只读 volatile 不可变快照（无锁），
 * 写方 synchronized + persist-then-swap（文件写成功才换内存引用）。
 * 启动加载绝不抛异常：JSON 坏 / 单节非法 → warn + 跳过，应用照常启动。
 *
 * @see RegionConfigInfo
 * @see CaptureRegion
 */
@Slf4j
@Component
public class RegionConfigService {

    /**
     * 工作目录下的区域配置文件。
     */
    private final Path configFile;

    /**
     * 取屏幕尺寸（生成种子时调枚举方法算矩形用）。
     */
    private final ScreenCapture capture;

    /**
     * 当前生效的覆盖表（不可变 Map，volatile 整体换引用，读方无锁）。
     * <p><b>不变式：表中永不含 {@code FULL_SCREEN}</b>——两个写入口
     * （{@link #parse} 跳过、{@link #put} 抛异常）都已拦截，
     * 因此读方法无需再特判，{@code resolve} 直接"文件优先、缺省回退枚举"。
     */
    private volatile Map<CaptureRegion, RegionConfigInfo> userCaptureConfigs = Collections.emptyMap();

    /**
     * 项目统一的 Jackson 实例（与 rotations / 角色档案同款用法）。
     */
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Autowired
    public RegionConfigService(ScreenCapture capture) {
        this.configFile = Paths.get("config", "capture-regions.json");
        this.capture = capture;
    }

    /**
     * 启动加载：文件不存在（或空白）→ 按枚举计算生成；已存在 → 跳过，按文件内容生效。
     */
    @PostConstruct
    public synchronized void loadOrCreate() {
        try {
            // 不存在（读作空串）与空白文件走同一条生成路径；已存在则解析生效
            String existing = Files.exists(configFile)
                    ? new String(Files.readAllBytes(configFile), StandardCharsets.UTF_8)
                    : "";
            if (existing.trim().isEmpty()) {
                userCaptureConfigs = calculateUserCaptureConfigMap();
                writeText(render(userCaptureConfigs));
                log.info("已生成截取区域配置文件（{} 项）: {}",
                        userCaptureConfigs.size(), configFile.toAbsolutePath());
            } else {
                userCaptureConfigs = parse(existing);
                log.info("截取区域配置已加载（{} 项）: {}", userCaptureConfigs.size(), configFile.toAbsolutePath());
            }
        } catch (Exception e) {
            log.warn("capture-regions.json 加载失败（全部区域按枚举计算处理）: {}", e.getMessage());
            userCaptureConfigs = Collections.emptyMap();
        }
    }

    /**
     * 解析区域边界：文件里有 → 文件值直接作为截屏条件；没有 → 回退枚举计算。
     * （{@code FULL_SCREEN} 不在表中，自然走到枚举分支。）
     */
    public Rectangle resolve(CaptureRegion region, Dimension screen) {
        RegionConfigInfo o = userCaptureConfigs.get(region);
        return o != null ? o.toRect(screen) : region.toBounds(screen);
    }

    /**
     * 该区域当前生效来源："AUTO"（枚举计算）或 "OVERRIDE"（文件）。
     */
    public String sourceOf(CaptureRegion region) {
        return userCaptureConfigs.containsKey(region) ? "OVERRIDE" : "AUTO";
    }

    /**
     * 取单个区域的覆盖值，文件里没有则返回 null。
     */
    public RegionConfigInfo getOverride(CaptureRegion region) {
        return userCaptureConfigs.get(region);
    }

    /**
     * 写入/更新单个区域（persist-then-swap：文件写成功才换内存引用）。
     *
     * @throws IllegalArgumentException 区域为 FULL_SCREEN 或参数非法
     * @throws IOException              文件写失败（内存保持原状）
     */
    public synchronized void put(CaptureRegion region, RegionConfigInfo override) throws IOException {
        requireOverridable(region);
        Objects.requireNonNull(override, "override");
        Map<CaptureRegion, RegionConfigInfo> next = new LinkedHashMap<>(userCaptureConfigs);
        next.put(region, override);
        persistAndSwap(next);
    }

    /**
     * 删除单个区域，恢复枚举计算。文件里没有时幂等（不重写文件）。
     */
    public synchronized void remove(CaptureRegion region) throws IOException {
        requireOverridable(region);
        if (!userCaptureConfigs.containsKey(region)) {
            return;
        }
        Map<CaptureRegion, RegionConfigInfo> next = new LinkedHashMap<>(userCaptureConfigs);
        next.remove(region);
        persistAndSwap(next);
    }

    /**
     * 配置文件绝对路径（供 API 展示 / 排查）。
     */
    public Path getConfigFile() {
        return configFile;
    }

    // ═══════════════════════════════════════════════
    //  内部实现
    // ═══════════════════════════════════════════════

    private static void requireOverridable(CaptureRegion region) {
        Objects.requireNonNull(region, "region");
        if (region == CaptureRegion.FULL_SCREEN) {
            throw new IllegalArgumentException("FULL_SCREEN 不支持覆盖");
        }
    }

    /**
     * 种子：对每个可覆盖区域调枚举 {@code toBounds(当前屏幕)} 算出矩形，
     * 反除屏幕尺寸换算成 4 位小数比例（{@link RegionConfigInfo#toRect} 用 round
     * 换算回去，保证逐像素还原枚举的计算结果）。
     */
    private Map<CaptureRegion, RegionConfigInfo> calculateUserCaptureConfigMap() {
        Dimension screen = capture.getScreenSize();
        Map<CaptureRegion, RegionConfigInfo> m = new LinkedHashMap<>();
        for (CaptureRegion r : CaptureRegion.values()) {
            if (r == CaptureRegion.FULL_SCREEN) {
                continue;
            }
            Rectangle b = r.toBounds(screen);
            m.put(r, RegionConfigInfo.of(
                    ratio(b.x, screen.width), ratio(b.y, screen.height),
                    ratio(b.width, screen.width), ratio(b.height, screen.height)));
        }
        return Collections.unmodifiableMap(m);
    }

    /**
     * 像素 → 4 位小数比例（0.7806 这样的可读精度，round 换算可精确还原）。
     */
    private static double ratio(int px, int total) {
        return Math.round(px * 10000.0 / total) / 10000.0;
    }

    private void persistAndSwap(Map<CaptureRegion, RegionConfigInfo> next) throws IOException {
        // next 是 put/remove 私有拷贝，无外部引用，直接包不可变即可
        Map<CaptureRegion, RegionConfigInfo> immutable = Collections.unmodifiableMap(next);
        writeText(render(immutable));
        this.userCaptureConfigs = immutable;
        log.info("截取区域配置已更新（{} 项）: {}", immutable.size(), configFile.toAbsolutePath());
    }

    /**
     * 渲染：按枚举声明序输出全部区域节，空表输出 {@code {}}。纯数据，无装饰键。
     */
    private String render(Map<CaptureRegion, RegionConfigInfo> map) throws IOException {
        ObjectNode root = MAPPER.createObjectNode();
        for (CaptureRegion r : CaptureRegion.values()) {
            RegionConfigInfo o = map.get(r);
            if (o == null) {
                continue;
            }
            ObjectNode section = root.putObject(r.name());
            section.put("x", o.getX());
            section.put("y", o.getY());
            section.put("w", o.getW());
            section.put("h", o.getH());
        }
        return MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(root) + "\n";
    }

    /**
     * 解析 JSON 为覆盖表。整体坏 JSON → 空表；单节非法 → warn + 跳过。
     * {@code _} 开头的键静默跳过。
     */
    private Map<CaptureRegion, RegionConfigInfo> parse(String jsonText) {
        JsonNode root;
        try {
            root = MAPPER.readTree(jsonText);
        } catch (IOException e) {
            log.warn("capture-regions.json 解析失败，全部按枚举计算处理: {}", e.getMessage());
            return Collections.emptyMap();
        }
        if (root == null || root.isNull()) {
            return Collections.emptyMap();
        }
        if (!root.isObject()) {
            log.warn("capture-regions.json 根节点不是对象结构，全部按枚举计算处理");
            return Collections.emptyMap();
        }

        Map<CaptureRegion, RegionConfigInfo> result = new LinkedHashMap<>();
        Iterator<String> names = root.fieldNames();
        while (names.hasNext()) {
            String name = names.next();
            if (name.startsWith("_")) {
                continue; // _ 前缀 = 备注键
            }
            CaptureRegion region = parseKey(name);
            if (region == null) {
                log.warn("capture-regions.json: 未知区域键 \"{}\"，已跳过", name);
                continue;
            }
            if (region == CaptureRegion.FULL_SCREEN) {
                log.warn("capture-regions.json: FULL_SCREEN 不支持覆盖，已跳过");
                continue;
            }
            RegionConfigInfo override = parseSection(region, root.get(name));
            if (override != null) {
                result.put(region, override);
            }
        }
        // map 只按键访问（render/GET 均按枚举序迭代），无需重排；整体不可变后赋给 volatile
        return Collections.unmodifiableMap(result);
    }

    /**
     * 解析单节 {x, y, w, h}；缺字段/非法 → warn + 跳过（该区域回退枚举计算）。
     * 历史文件里残留的 {@code mode} 等多余键直接忽略。
     */
    private RegionConfigInfo parseSection(CaptureRegion region, JsonNode section) {
        if (section == null || !section.isObject()) {
            log.warn("capture-regions.json: {} 节不是对象结构，已跳过", region.name());
            return null;
        }
        Double x = asNumber(section.get("x"));
        Double y = asNumber(section.get("y"));
        Double w = asNumber(section.get("w"));
        Double h = asNumber(section.get("h"));
        if (x == null || y == null || w == null || h == null) {
            log.warn("capture-regions.json: {} 的 x/y/w/h 缺失或非数值，已跳过", region.name());
            return null;
        }
        try {
            return RegionConfigInfo.of(x, y, w, h);
        } catch (IllegalArgumentException e) {
            log.warn("capture-regions.json: {} 参数非法（{}），已跳过", region.name(), e.getMessage());
            return null;
        }
    }

    /**
     * 严格区域键解析：归一化后按枚举 key 匹配，未知返回 null。
     * <p><b>不能用 {@code CaptureRegion.from()}</b>——它对未知键回落 FULL_SCREEN。
     */
    public static CaptureRegion parseKey(String key) {
        if (key == null) {
            return null;
        }
        String n = key.trim().toUpperCase().replace('-', '_').replace(' ', '_');
        for (CaptureRegion region : CaptureRegion.values()) {
            if (region.getKey().equalsIgnoreCase(n)) {
                return region;
            }
        }
        return null;
    }

    private static Double asNumber(JsonNode node) {
        return node != null && node.isNumber() ? node.asDouble() : null;
    }

    /**
     * 原子写入（临时文件 + move），任何时刻文件都是完整可解析的。
     */
    private void writeText(String content) throws IOException {
        Path parent = configFile.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Path tmp = configFile.resolveSibling(configFile.getFileName() + ".tmp");
        try (Writer writer = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
            writer.write(content);
        }
        try {
            Files.move(tmp, configFile,
                    StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tmp, configFile, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
