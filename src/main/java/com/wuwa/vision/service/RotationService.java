package com.wuwa.vision.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wuwa.vision.engine.model.Rotation;
import com.wuwa.vision.vo.RotationSummaryVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import javax.annotation.PostConstruct;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * 轴文件管理服务。
 * <p>
 * 轴文件存放在 {user.dir}/rotations/ 目录，服务启动时自动扫描。
 * <p>
 * 存储 key 即文件名（去掉 .json），是轴的唯一标识；JSON 的 name 字段仅保留作兼容用途，
 * 不参与识别，扫描/导入时会统一同步为文件名。
 */
@Slf4j
@Service
public class RotationService {

    /**
     * 轴文件存放目录（相对于 user.dir）
     */
    private static final String ROTATIONS_DIR = "rotations";

    private final ObjectMapper jsonMapper = new ObjectMapper();
    private final Map<String, Rotation> store = new ConcurrentHashMap<>();

    /**
     * 时间戳格式：yyyy-MM-dd HH:mm:ss（本地时间，24 小时制）
     */
    private static final DateTimeFormatter TIMESTAMP_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private Path rotationsPath;

    @PostConstruct
    public void init() {
        rotationsPath = Paths.get(System.getProperty("user.dir"), ROTATIONS_DIR);
        try {
            Files.createDirectories(rotationsPath);
            // 从 classpath 复制 demo-rotation.json 到工作目录
            copyDemoIfAbsent();
            // 扫描已有轴文件
            scanRotations();
        } catch (IOException e) {
            log.error("初始化轴目录失败", e);
        }
        log.info("RotationService 就绪，已加载 {} 个轴", store.size());
    }

    // ── 公开 API ────────────────────────────────────

    /**
     * 列出所有已加载的轴（摘要信息）
     */
    public List<RotationSummaryVO> listAll() {
        return store.entrySet().stream().map(entry -> {
            Rotation r = entry.getValue();
            return new RotationSummaryVO()
                    .setId(entry.getKey())
                    .setName(r.getName())
                    .setAuthor(r.getAuthor())
                    .setGameVersion(r.getGameVersion())
                    .setCreatedAt(r.getCreatedAt())
                    .setUpdatedAt(r.getUpdatedAt())
                    .setCharacters(r.getCharacterSequences().stream()
                            .map(com.wuwa.vision.engine.model.CharacterSequence::getCharacterName)
                            .collect(Collectors.toList()))
                    .setCharacterCount(r.getCharacterSequences().size())
                    .setStepCount(r.getCharacterSequences().stream()
                            .mapToInt(seq -> seq.getActions() == null ? 0 : seq.getActions().size())
                            .sum());
        }).collect(Collectors.toList());
    }

    /**
     * 根据存储 key（轴文件名去 .json）获取完整轴数据
     */
    public Rotation getByKey(String key) {
        return store.get(key);
    }

    /**
     * 查找与给定 key 仅大小写不同的已存在 key（Windows 文件系统不区分大小写）
     */
    public String findKeyIgnoreCase(String name) {
        for (String key : store.keySet()) {
            if (key.equalsIgnoreCase(name)) {
                return key;
            }
        }
        return null;
    }

    /**
     * 导入轴（JSON 字符串），key 为轴文件名（去 .json），是轴的唯一标识
     */
    public Rotation importFromJson(String key, String json) throws IOException {
        Rotation rotation = jsonMapper.readValue(json, Rotation.class);
        // 文件名即唯一标识：name 仅是保留的兼容字段，始终写成与文件名一致
        rotation.setName(key);

        // 创建时间由后端维护：更新已有轴时沿用原值，新轴则用当前时间（也接受导入 JSON 里自带的值）
        Rotation existing = store.get(key);
        // yyyy-MM-dd HH:mm:ss 本地时间，便于直接阅读
        String now = LocalDateTime.now().format(TIMESTAMP_FORMAT);
        if (existing != null && existing.getCreatedAt() != null
                && !existing.getCreatedAt().trim().isEmpty()) {
            rotation.setCreatedAt(existing.getCreatedAt());
        } else if (rotation.getCreatedAt() == null
                || rotation.getCreatedAt().trim().isEmpty()) {
            rotation.setCreatedAt(now);
        }
        rotation.setUpdatedAt(now);

        store.put(key, rotation);

        // 写入文件
        Path file = rotationsPath.resolve(key + ".json");
        jsonMapper.writerWithDefaultPrettyPrinter().writeValue(file.toFile(), rotation);

        log.info("导入轴: {}", rotation.getName());
        return rotation;
    }

    /**
     * 删除轴
     */
    public boolean delete(String key) {
        Rotation removed = store.remove(key);
        if (removed != null) {
            try {
                Files.deleteIfExists(rotationsPath.resolve(key + ".json"));
                log.info("删除轴: {}", removed.getName());
            } catch (IOException e) {
                log.warn("删除轴文件失败", e);
            }
            return true;
        }
        return false;
    }

    /**
     * 重新加载（适用外部修改后手动刷新）
     */
    public void reload() {
        store.clear();
        scanRotations();
    }

    public int count() {
        return store.size();
    }

    // ── 内部 ────────────────────────────────────────

    private void scanRotations() {
        File dir = rotationsPath.toFile();
        File[] files = dir.listFiles((d, name) -> name.endsWith(".json"));
        if (files == null) return;

        for (File file : files) {
            try {
                String key = file.getName().replace(".json", "");
                Rotation r = jsonMapper.readValue(file, Rotation.class);
                // 文件名是唯一标识；name 不参与识别，内存中统一同步为文件名，
                // 这样引擎提示、控制台「当前轴」等既有读取 name 的地方也显示文件名
                r.setName(key);
                store.put(key, r);
                log.debug("加载轴: {}", key);
            } catch (IOException e) {
                log.warn("解析轴文件失败: {}", file.getName(), e);
            }
        }
    }

    /**
     * 如果 rotations 目录下没有文件，从 classpath 复制 demo
     */
    private void copyDemoIfAbsent() throws IOException {
        File dir = rotationsPath.toFile();
        File[] files = dir.listFiles((d, name) -> name.endsWith(".json"));
        if (files != null && files.length > 0) return;

        // 读取 classpath 上的 demo-rotation.json
        java.io.InputStream is = getClass().getClassLoader()
                .getResourceAsStream("rotations/demo-rotation.json");
        if (is != null) {
            Files.copy(is, rotationsPath.resolve("demo-rotation.json"));
            is.close();
            log.info("已复制演示轴到 {}", rotationsPath);
        }
    }
}
