package com.wuwa.vision.asset.controller;

import com.wuwa.vision.asset.AssetResourceService;
import com.wuwa.vision.asset.enums.AssetKind;
import com.wuwa.vision.asset.model.CharacterMeta;
import com.wuwa.vision.asset.model.ImageAssetMeta;
import com.wuwa.vision.asset.vo.AssetVO;
import com.wuwa.vision.asset.vo.CharacterDetailVO;
import com.wuwa.vision.asset.vo.CharacterSummaryVO;
import com.wuwa.vision.vo.StatusResponse;
import io.swagger.annotations.Api;
import io.swagger.annotations.ApiOperation;
import io.swagger.annotations.ApiParam;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 静态资源管理 REST API — 角色档案查询 + 图片预览。
 *
 * <p>供资源管理页面（{@code /assets}）使用：
 * <pre>
 *   GET  /api/assets/characters              角色列表（含头像预览 URL）
 *   GET  /api/assets/characters/{id}         角色详情（含全部图片资源档案）
 *   GET  /api/assets/characters/{id}/skills  该角色的技能类图片
 *   GET  /api/assets/echoes                  声骸列表（含预览 URL）
 *   GET  /api/assets/image?path=...          图片/蒙版预览（原文件字节）
 *   GET  /api/assets/validate                校验资源档案
 *   POST /api/assets/reload                  重新扫描资源目录
 * </pre>
 */
@Slf4j
@Api(tags = "资源管理 API")
@RestController
@RequestMapping("/api/assets")
@RequiredArgsConstructor
public class AssetController {

    private final AssetResourceService assetResourceService;

    @ApiOperation("角色列表（含头像预览 URL）")
    @GetMapping("/characters")
    public List<CharacterSummaryVO> listCharacters() {
        return assetResourceService.listCharacters().stream()
                .map(meta -> {
                    int assetCount = meta.getAssets().size();
                    int skillCount = (int) meta.getAssets().stream()
                            .filter(a -> isSkillKind(a))
                            .count();
                    return CharacterSummaryVO.of(meta, portraitUrl(meta, false),
                            portraitUrl(meta, true), portraitMaskUrl(meta),
                            portraitCount(meta), assetCount, skillCount);
                })
                .collect(Collectors.toList());
    }

    @ApiOperation("角色详情（含全部图片资源档案）")
    @GetMapping("/characters/{id}")
    public ResponseEntity<CharacterDetailVO> getCharacter(
            @ApiParam("角色 id") @PathVariable String id) {
        CharacterMeta meta = assetResourceService.getCharacter(id);
        if (meta == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(CharacterDetailVO.of(meta));
    }

    @ApiOperation("模糊搜索角色（按 nameCn）")
    @GetMapping("/characters/search")
    public List<CharacterSummaryVO> searchCharacters(@RequestParam String q) {
        String keyword = q.toLowerCase().trim();
        return assetResourceService.listCharacters().stream()
                .filter(c -> c.getNameCn() != null && c.getNameCn().toLowerCase().contains(keyword))
                .map(meta -> {
                    int assetCount = meta.getAssets().size();
                    int skillCount = (int) meta.getAssets().stream()
                            .filter(this::isSkillKind)
                            .count();
                    return CharacterSummaryVO.of(meta, portraitUrl(meta, false),
                            portraitUrl(meta, true), portraitMaskUrl(meta),
                            portraitCount(meta), assetCount, skillCount);
                })
                .collect(Collectors.toList());
    }

    @ApiOperation("角色的技能类图片（SKILL_* / HEAVY_ATTACK_* / DODGE_* / ULT_*）")
    @GetMapping("/characters/{id}/skills")
    public ResponseEntity<List<AssetVO>> listSkills(
            @ApiParam("角色 id") @PathVariable String id) {
        CharacterMeta meta = assetResourceService.getCharacter(id);
        if (meta == null) {
            return ResponseEntity.notFound().build();
        }
        List<AssetVO> skills = meta.getAssets().stream()
                .filter(this::isSkillKind)
                .map(AssetVO::of)
                .collect(Collectors.toList());
        return ResponseEntity.ok(skills);
    }

    @ApiOperation("声骸列表（含预览 URL）")
    @GetMapping("/echoes")
    public List<AssetVO> listEchoes() {
        return assetResourceService.listEchoes().stream()
                .map(AssetVO::of)
                .collect(Collectors.toList());
    }

    @ApiOperation("图片/蒙版预览（返回原始图片字节）")
    @GetMapping("/image")
    public ResponseEntity<byte[]> image(
            @ApiParam("相对资源根目录的路径，如 characters/jinxi/jinxi_head.png")
            @RequestParam String path) {
        if (path.contains("..")) {
            return ResponseEntity.badRequest().build();
        }
        try (InputStream is = assetResourceService.openAsset(path)) {
            return ResponseEntity.ok()
                    .contentType(MediaType.IMAGE_PNG)
                    .body(readAll(is));
        } catch (IOException e) {
            log.warn("图片读取失败: {}", path, e);
            return ResponseEntity.notFound().build();
        }
    }

    @ApiOperation("校验全部资源档案（缺文件、缺字段等问题清单）")
    @GetMapping("/validate")
    public List<String> validate() {
        return assetResourceService.validate();
    }

    @ApiOperation("重新扫描资源目录")
    @PostMapping("/reload")
    public StatusResponse reload() {
        assetResourceService.reload();
        return new StatusResponse()
                .setStatus("reloaded")
                .setCount(assetResourceService.listCharacters().size());
    }

    /**
     * 是否技能类图片（SKILL / HEAVY_ATTACK / DODGE / ULT）
     */
    private boolean isSkillKind(ImageAssetMeta asset) {
        return asset.getKind() == AssetKind.SKILL
                || asset.getKind() == AssetKind.HEAVY_ATTACK
                || asset.getKind() == AssetKind.DODGE
                || asset.getKind() == AssetKind.ULT;
    }

    /**
     * 取角色头像资源的预览 URL（无头像返回 null）。
     *
     * @param origin true 取原文件（originFilePath）的 URL，false 取处理图（file）的 URL
     */
    private String portraitUrl(CharacterMeta meta, boolean origin) {
        Function<AssetVO, String> pick = origin ? AssetVO::getOrginImageUrl : AssetVO::getImageUrl;
        return portraitUrl(meta, pick);
    }

    /**
     * 取角色头像资源的蒙版预览 URL（无头像或档案未配 maskFilePath 时为 null）
     */
    private String portraitMaskUrl(CharacterMeta meta) {
        return portraitUrl(meta, AssetVO::getMaskUrl);
    }

    /**
     * 头像套数（默认皮肤 + 时装），供列表页判断是否需要「切换头像」入口
     */
    private int portraitCount(CharacterMeta meta) {
        return (int) meta.getAssets().stream()
                .filter(a -> a.getKind() == AssetKind.PORTRAIT)
                .count();
    }

    /**
     * 按指定字段（处理图 / 原图 / 蒙版）取第一个头像资源的预览 URL
     */
    private String portraitUrl(CharacterMeta meta, Function<AssetVO, String> pick) {
        return meta.getAssets().stream()
                .filter(a -> a.getKind() == AssetKind.PORTRAIT)
                .map(AssetVO::of)
                .map(pick)
                .filter(url -> url != null)
                .findFirst()
                .orElse(null);
    }

    private static byte[] readAll(InputStream is) throws IOException {
        java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();
        byte[] chunk = new byte[8192];
        int n;
        while ((n = is.read(chunk)) != -1) {
            buffer.write(chunk, 0, n);
        }
        return buffer.toByteArray();
    }
}
