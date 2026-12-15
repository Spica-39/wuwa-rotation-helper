package com.wuwa.vision.config;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.extern.slf4j.Slf4j;

import javax.annotation.PostConstruct;
import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.Map;

/**
 * 外部 JSON 设置文件（{@code config/*-settings.json}）管理基类。
 *
 * <h3>生命周期</h3>
 * <ol>
 *   <li><b>启动</b>：文件不存在（或空白）→ 用当前生效值（jar 内默认值）渲染种子写入；
 *       已存在 → 解析并 {@link #apply} 到配置 Bean</li>
 *   <li><b>运行</b>：设置 API 调 {@link #save} 合并写入
 *       （临时文件 + 原子 move，任何时刻文件都是完整可解析的）</li>
 * </ol>
 *
 * <p>整体坏 JSON / 根节点非法 → warn + 跳过 apply（保持当前值），不阻断启动；
 * 更新时（{@code save}）解析失败则抛 IOException，不覆盖原文件。
 * 键名一律点分路径（如 {@code strategies.white-mask}），
 * {@code _} 开头的键当备注，解析时静默跳过。
 *
 * @see OverlayConfigService
 * @see MatchConfigService
 */
@Slf4j
public abstract class AbstractJsonSettingsService {

    /**
     * 项目统一的 Jackson 实例（与 capture-regions / rotations 同款用法）。
     */
    protected static final ObjectMapper MAPPER = new ObjectMapper();

    /**
     * 工作目录下的设置文件。
     */
    private final Path configFile;

    protected AbstractJsonSettingsService(String fileName) {
        this.configFile = Paths.get("config", fileName);
    }

    /**
     * 启动加载：不存在（或空白）→ 按当前生效值生成种子；已存在 → apply 到配置 Bean。
     */
    @PostConstruct
    public synchronized void loadOrCreate() {
        try {
            String existing = Files.exists(configFile)
                    ? new String(Files.readAllBytes(configFile), StandardCharsets.UTF_8)
                    : "";
            if (existing.trim().isEmpty()) {
                writeText(renderSeed());
                log.info("已生成设置文件: {}", configFile.toAbsolutePath());
            } else {
                ObjectNode root = parseLenient(existing);
                if (root != null) {
                    apply(root);
                    log.info("设置文件已加载: {}", configFile.toAbsolutePath());
                }
            }
        } catch (Exception e) {
            // 加载失败不阻断启动：保持当前生效值（jar 内默认）
            log.warn("{} 加载失败（保持当前值）: {}", configFile.getFileName(), e.getMessage());
        }
    }

    /**
     * 用当前生效值渲染种子 JSON（文件不存在时生成，供用户手改）。
     */
    protected abstract String renderSeed();

    /**
     * 把文件里的值覆盖到配置 Bean 上。缺失键保留当前值，未知键 warn + 跳过，
     * {@code _} 开头的键静默跳过。
     */
    protected abstract void apply(ObjectNode root);

    /**
     * 点分键是否允许 API 写入（白名单）。
     */
    protected abstract boolean isAllowedKey(String dottedKey);

    /**
     * 合并写入若干配置项（点分键 → 值），不存在的父级节点自动创建。
     * 仅落盘，内存生效由调用方另行处理。
     *
     * @throws IllegalArgumentException 存在白名单外的键
     * @throws IOException              文件读写或既有内容解析失败（原文件不被破坏）
     */
    public synchronized void save(Map<String, Object> values) throws IOException {
        for (String key : values.keySet()) {
            if (!isAllowedKey(key)) {
                throw new IllegalArgumentException("不允许写入的配置项: " + key);
            }
        }
        ObjectNode root = loadForUpdate();
        for (Map.Entry<String, Object> e : values.entrySet()) {
            setPath(root, e.getKey(), e.getValue());
        }
        writeText(pretty(root));
        log.info("设置已写入 {}: {}", configFile.toAbsolutePath(), values);
    }

    /**
     * 设置文件绝对路径（供 API 展示 / 排查）。
     */
    public Path getConfigFile() {
        return configFile;
    }

    // ═══════════════════════════════════════════════
    //  内部实现
    // ═══════════════════════════════════════════════

    /**
     * 整体坏 JSON / 根节点不是对象 → warn + 返回 null（调用方跳过 apply）。
     */
    private ObjectNode parseLenient(String jsonText) {
        JsonNode root;
        try {
            root = MAPPER.readTree(jsonText);
        } catch (IOException e) {
            log.warn("{} 解析失败，保持当前值: {}", configFile.getFileName(), e.getMessage());
            return null;
        }
        if (root == null || root.isNull()) {
            return null;
        }
        if (!root.isObject()) {
            log.warn("{} 根节点不是对象结构，保持当前值", configFile.getFileName());
            return null;
        }
        return (ObjectNode) root;
    }

    /**
     * 更新前读取既有文件；不存在 / 空白 → 空对象；内容非法 → IOException（不覆盖原文件）。
     */
    private ObjectNode loadForUpdate() throws IOException {
        if (!Files.exists(configFile)) {
            return MAPPER.createObjectNode();
        }
        String text = new String(Files.readAllBytes(configFile), StandardCharsets.UTF_8);
        if (text.trim().isEmpty()) {
            return MAPPER.createObjectNode();
        }
        JsonNode root;
        try {
            root = MAPPER.readTree(text);
        } catch (JsonProcessingException e) {
            throw new IOException("配置文件解析失败（保留原文件未修改）: " + e.getMessage(), e);
        }
        if (root == null || !root.isObject()) {
            throw new IOException("配置文件根节点不是对象结构（保留原文件未修改）");
        }
        return (ObjectNode) root;
    }

    /**
     * 按点分路径写入值，路径上非对象的中间节点会被替换为对象。
     */
    private void setPath(ObjectNode root, String dottedKey, Object value) {
        String[] parts = dottedKey.split("\\.");
        ObjectNode cur = root;
        for (int i = 0; i < parts.length - 1; i++) {
            JsonNode next = cur.get(parts[i]);
            if (!(next instanceof ObjectNode)) {
                next = cur.putObject(parts[i]);
            }
            cur = (ObjectNode) next;
        }
        cur.set(parts[parts.length - 1], MAPPER.valueToTree(value));
    }

    /**
     * 带默认缩进的 pretty JSON + 末尾换行（与 capture-regions.json 风格一致）。
     */
    protected static String pretty(ObjectNode root) throws IOException {
        return MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(root) + "\n";
    }

    /**
     * 临时文件 + 原子 move 写入，保证任何时刻文件都是完整可解析的。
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
