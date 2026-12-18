package com.wuwa.vision.recognition;

import lombok.extern.slf4j.Slf4j;
import org.bytedeco.javacpp.BytePointer;
import org.bytedeco.javacv.Java2DFrameConverter;
import org.bytedeco.javacv.OpenCVFrameConverter;
import org.bytedeco.opencv.opencv_core.Mat;
import org.bytedeco.opencv.opencv_core.Rect;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.bytedeco.opencv.global.opencv_core.*;
import static org.bytedeco.opencv.global.opencv_imgcodecs.IMREAD_UNCHANGED;
import static org.bytedeco.opencv.global.opencv_imgcodecs.imdecode;
import static org.bytedeco.opencv.global.opencv_imgcodecs.imencode;
import static org.bytedeco.opencv.global.opencv_imgcodecs.imread;
import static org.bytedeco.opencv.global.opencv_imgproc.COLOR_BGRA2BGR;
import static org.bytedeco.opencv.global.opencv_imgproc.COLOR_BGRA2GRAY;
import static org.bytedeco.opencv.global.opencv_imgproc.COLOR_BGR2GRAY;
import static org.bytedeco.opencv.global.opencv_imgproc.COLOR_GRAY2BGR;
import static org.bytedeco.opencv.global.opencv_imgproc.THRESH_BINARY;
import static org.bytedeco.opencv.global.opencv_imgproc.boundingRect;
import static org.bytedeco.opencv.global.opencv_imgproc.cvtColor;
import static org.bytedeco.opencv.global.opencv_imgproc.threshold;

/**
 * OpenCV Mat 工具类 —— 图像转换、模板加载、生命周期管理。
 *
 * <p>所有方法均为静态无状态方法，可在任何地方直接使用，不依赖 Spring 容器。
 *
 * <h3>职责范围</h3>
 * <ul>
 *   <li>BufferedImage ↔ OpenCV Mat 转换</li>
 *   <li>模板图片加载（classpath / 文件系统 / OpenCV 直读三路兜底）</li>
 *   <li>Mat 有效性检查与安全释放</li>
 *   <li>路径辅助方法</li>
 * </ul>
 */
@Slf4j
public final class MatHelper {

    private MatHelper() {
        // 工具类，禁止实例化
    }

    // ── JavaCV 转换器（线程安全，全局复用） ────────

    /**
     * BufferedImage → JavaCV Frame。
     * JavaCV 官方转换器，正确处理 ARGB→BGR 像素格式转换。
     */
    static final Java2DFrameConverter JAVA2D_CONVERTER = new Java2DFrameConverter();

    /**
     * JavaCV Frame → OpenCV Mat。
     * 将 Frame 包装为 OpenCV 原生矩阵，零拷贝。
     */
    static final OpenCVFrameConverter.ToMat TO_MAT = new OpenCVFrameConverter.ToMat();

    // ═══════════════════════════════════════════════
    //  图像转换
    // ═══════════════════════════════════════════════

    /**
     * BufferedImage → OpenCV Mat。
     *
     * <p>转换链路：
     * <pre>
     *   BufferedImage (ARGB, Java2D)
     *     → Java2DFrameConverter.convert()
     *       → JavaCV Frame (BGR, 3 通道)
     *         → OpenCVFrameConverter.ToMat.convert()
     *           → OpenCV Mat (BGR, 3 通道, CV_8UC3)
     * </pre>
     *
     * <p><b>注意</b>：{@link Java2DFrameConverter} 对 {@code TYPE_INT_RGB}
     * （Robot.createScreenCapture 的输出类型）转换有缺陷——B 通道会被置 0、G/R 通道错位，
     * 导致颜色损坏、匹配分数大幅下降。因此非 {@code TYPE_3BYTE_BGR} 的图像
     * 会先归一化为 {@code TYPE_3BYTE_BGR} 再转换。
     *
     * @param image Java 截图
     * @return OpenCV Mat，调用方负责释放
     */
    public static Mat bufferedImageToMat(BufferedImage image) {
        // TODO CHECK
        BufferedImage normalized = normalizeTo3ByteBgr(image);
        Mat raw = TO_MAT.convert(JAVA2D_CONVERTER.convert(normalized));
        Mat bgr = toBgr(raw);
        release(raw);
        return bgr;
    }

    /**
     * 把任意 BufferedImage 归一化为 TYPE_3BYTE_BGR。
     *
     * <p>Java2DFrameConverter 只对 TYPE_3BYTE_BGR 等 byte 缓冲类型的图像转换正确，
     * 对 TYPE_INT_RGB（Robot 截屏输出）会把 B 通道置 0、G/R 错位。
     * 用 drawImage 重绘到 3BYTE_BGR 画布可保证所有输入类型得到一致的正确 BGR 像素。
     */
    private static BufferedImage normalizeTo3ByteBgr(BufferedImage image) {
        if (image.getType() == BufferedImage.TYPE_3BYTE_BGR) {
            return image;
        }
        BufferedImage converted = new BufferedImage(image.getWidth(), image.getHeight(),
                BufferedImage.TYPE_3BYTE_BGR);
        Graphics2D g = converted.createGraphics();
        try {
            g.drawImage(image, 0, 0, null);
        } finally {
            g.dispose();
        }
        return converted;
    }

    /**
     * 从文件系统读取图片，支持中文/Unicode 路径，并使用 {@code IMREAD_UNCHANGED}
     * 保留 alpha 通道。
     *
     * <p>Windows 下 OpenCV 的 {@code imread} 内部使用窄字符路径，遇到中文目录
     * （如 {@code D:\鸣潮资源\...}）会直接返回空 Mat。这里先用 Java NIO 把文件
     * 读成字节，再交给 {@code imdecode}，避开 OpenCV 对路径的编码处理。</p>
     *
     * @param path 图片路径
     * @return 图片 Mat，调用方负责释放；读取失败返回空 Mat
     */
    public static Mat loadImage(Path path) {
        if (path == null) {
            return new Mat();
        }
        try {
            byte[] data = Files.readAllBytes(path);
            if (data.length == 0) {
                return new Mat();
            }
            Mat buffer = new Mat(data);
            try {
                Mat image = imdecode(buffer, IMREAD_UNCHANGED);
                return image == null ? new Mat() : image;
            } finally {
                release(buffer);
            }
        } catch (IOException | RuntimeException e) {
            log.warn("读取图片失败: {}", path, e);
            return new Mat();
        }
    }

    /**
     * 把 Mat 编码成 PNG 写入文件，支持中文/Unicode 路径，并保留 alpha 通道。
     *
     * <p>与 {@link #loadImage(Path)} 同理：先用 {@code imencode} 编码到内存，
     * 再用 Java NIO 写盘，避开 OpenCV 的窄字符路径。</p>
     *
     * @param target 目标 PNG 路径
     * @param mat    要保存的图像
     * @throws IOException 目录创建、编码或写盘失败
     */
    public static void savePng(Path target, Mat mat) throws IOException {
        if (target == null) {
            throw new IOException("目标路径不能为空");
        }
        if (mat == null || mat.empty()) {
            throw new IOException("待保存的图像为空: " + target);
        }
        Path abs = target.toAbsolutePath();
        Path parent = abs.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        BytePointer buffer = new BytePointer();
        try {
            if (!imencode(".png", mat, buffer)) {
                throw new IOException("PNG 编码失败: " + abs);
            }
            byte[] data = new byte[(int) buffer.limit()];
            buffer.get(data);
            Files.write(abs, data);
        } catch (RuntimeException e) {
            throw new IOException("PNG 编码失败: " + abs, e);
        } finally {
            buffer.close();
        }
    }

    /**
     * 加载模板图片，按以下顺序查找：
     * <ol>
     *   <li><b>classpath</b> — {@code templates/sanhua.png} 从 resources 目录加载</li>
     *   <li><b>绝对/相对路径</b> — {@code C:\templates\sanhua.png} 或 {@code ./templates/sanhua.png}</li>
     *   <li><b>OpenCV 直读</b> — 将路径原样传给 {@code imread}（最后尝试）</li>
     * </ol>
     *
     * <p>文件系统路径走 {@link #loadImage(Path)}，支持中文目录；使用
     * {@code IMREAD_UNCHANGED} 保留 alpha 通道。
     *
     * @param path 模板路径
     * @return 模板 Mat，调用方负责释放；若所有方式均失败则返回空 Mat
     */
    public static Mat loadTemplate(String path) {
        if (path == null || path.trim().isEmpty()) return new Mat();
        // 1) 文件系统绝对/相对路径。
        //    必须先于 classpath 查询：打包后的 fat jar 里类加载器是
        //    LaunchedURLClassLoader（jar 嵌套 URL），JDK8 的 URLClassPath 对
        //    "D:\...\xxx.png" 这种带盘符的绝对路径会抛 IllegalArgumentException("name")，
        //    导致文件明明存在却读不到（IDE 直接跑目录 classpath 时不会触发）。
        File f = new File(path);
        if (f.exists()) return loadImage(f.toPath());
        // 2) classpath: resources 目录下的文件（只查相对资源名，类加载器异常一律兜底）
        if (!f.isAbsolute()) {
            String resource = path.replace('\\', '/');
            while (resource.startsWith("/")) resource = resource.substring(1);
            try {
                URL url = MatHelper.class.getClassLoader().getResource(resource);
                if (url != null) {
                    try {
                        File cf = new File(url.toURI());
                        if (cf.exists()) return loadImage(cf.toPath());
                    } catch (Exception ignored) {
                        // URI 转换失败，继续尝试其他方式
                    }
                }
            } catch (RuntimeException ignored) {
                // 类加载器不接受这个资源名，继续走文件系统
            }
        }
        // 3) 直接传给 OpenCV（可能是 OpenCV 能识别的特殊路径）
        return imread(path, IMREAD_UNCHANGED);
    }

    /**
     * 加载 mask 蒙版文件，并归一化为 OpenCV 匹配所需的<b>单通道 8 位</b>灰度图。
     *
     * <p>蒙版文件通常是黑白 PNG（{@code TemplateAssetProcessor} 生成的 {@code _mask.png}），
     * 加载后若不是单通道（如带 alpha 的 PNG 或三通道黑白图），统一转灰度，
     * 保证 {@code matchTemplate} 的 mask 参数类型合法。
     *
     * @param path 蒙版文件路径（查找顺序同 {@link #loadTemplate}）
     * @return 单通道蒙版 Mat，调用方负责释放；加载失败返回空 Mat
     */
    public static Mat loadMask(String path) {
        Mat raw = loadTemplate(path);
        if (isInvalid(raw)) {
            return raw;
        }
        if (raw.channels() == 1) {
            return raw;
        }
        Mat gray = new Mat();
        cvtColor(raw, gray, raw.channels() == 4 ? COLOR_BGRA2GRAY : COLOR_BGR2GRAY);
        release(raw);
        return gray;
    }

    /**
     * 将模板规范化为可与截图匹配的 BGR 图，并在 PNG 带 alpha 时生成匹配 mask。
     *
     * <p>透明边框会被裁掉，否则大量透明像素会作为黑色/随机背景进入模板匹配；
     * alpha mask 用于让 OpenCV 只比较实际图标形状。
     * Rect 负责 减少计算范围
     * mask 负责 精确忽略透明区域</p>
     */
    public static PreparedTemplate prepareTemplate(Mat src) {
        // 判断是否存在最后一个透明alpha通道，即是否为带透明信息的 PNG
        if (src.channels() != 4) {
            return new PreparedTemplate(toBgr(src), null, 0, 0);
        }
        // 透明矩阵，取出每个像素的透明度值
        Mat alpha = new Mat();
        // 蒙版mask矩阵，待填充
        Mat mask = new Mat();
        // channel 0 = B，蓝色
        // channel 1 = G，绿色
        // channel 2 = R，红色
        // channel 3 = Alpha，透明度，0~255，透明->不透明
        extractChannel(src, alpha, 3);
        // 透明度小于等于10的判定为透明，将计算结果赋值给mask
        threshold(alpha, mask, 10, 255, THRESH_BINARY);
        // 所有非零像素的位置，然后包住它们，取出矩形区域的坐标，即取出有值的大致矩形范围坐标
        // 这个矩形可能还存在需要处理的像素，因为图片内容一般都是复杂的多边形
        Rect bounds = boundingRect(mask);
        // 如果不存在值直接返回为空mask
        if (bounds.width() <= 0 || bounds.height() <= 0) {
            release(alpha);
            release(mask);
            return new PreparedTemplate(new Mat(), null, 0, 0);
        }
        // 根据之前的矩形范围坐标，裁剪原图
        Mat croppedSrc = new Mat(src, bounds);
        // 根据之前的矩形范围坐标，裁剪mask，本质还是依赖于引用mask，基于规则拿出一个视图
        Mat croppedMaskView = new Mat(mask, bounds);
        // 去掉Alpha通道的原图矩阵，待填充
        Mat croppedColor = new Mat();
        // 把裁剪后的四通道图片（BGRA）转换成三通道图片（BGR），去掉 Alpha 通道
        cvtColor(croppedSrc, croppedColor, COLOR_BGRA2BGR);
        // 创建一个真正独立的 mask 副本，不依赖于原mask
        Mat croppedMask = croppedMaskView.clone();
        // 创建一个与模板大小和类型一致的全零矩阵（黑色BGR图片）
        // 后续通过mask只复制有效图像区域，生成最终模板
        Mat image = Mat.zeros(croppedColor.size(), croppedColor.type()).asMat();
        // 根据 mask，把 croppedColor 中对应位置的像素复制到 image
        // image作为全黑画布，根据mask对应255位置上的点位，将croppedColor，赋值到image
        croppedColor.copyTo(image, croppedMask);

        // 释放资源
        release(alpha);
        release(mask);
        release(croppedSrc);
        release(croppedMaskView);
        release(croppedColor);
        // image：一个 BGR 图片矩阵（image），透明部分为全黑
        // croppedMask：mask 蒙版矩阵，内部只有一个通道，存了0和255的值，标识透明和不透明
        return new PreparedTemplate(image, croppedMask, bounds.x(), bounds.y());
    }

    /**
     * 通过 alpha 通道阈值过滤模板，生成可匹配的 BGR 图 + mask。
     *
     * <p>与 {@link #prepareTemplate(Mat)} 的区别：
     * <ul>
     *   <li>alpha > 252 的像素 → 视为 <b>有效图像</b>（不透明前景）</li>
     *   <li>alpha ≤ 252 的像素 → 视为 <b>mask 区域</b>（半透明 / 全透明）</li>
     * </ul>
     *
     * <p>适用场景：图标边缘存在半透明抗锯齿像素时，
     * 用较高阈值（252）把它们归入 mask，避免影响匹配精度。
     *
     * <p>不进行裁剪，保持原模板尺寸，确保所有模板大小一致。
     *
     * @param src 带 alpha 通道的 BGRA Mat（4 通道）
     * @return PreparedTemplate，调用方负责释放；若非 4 通道或内容为空则返回空模板
     */
    public static PreparedTemplate prepareTemplateAlphaFiltered(Mat src) {
        if (src.channels() != 4) {
            return new PreparedTemplate(toBgr(src), null, 0, 0);
        }
        // 提取 alpha 通道
        Mat alpha = new Mat();
        extractChannel(src, alpha, 3);
        // alpha > 252 → 255（有效前景），alpha ≤ 252 → 0（mask）
        Mat mask = new Mat();
        threshold(alpha, mask, 252, 255, THRESH_BINARY);
        // BGRA → BGR，去掉 alpha 通道
        Mat bgr = new Mat();
        cvtColor(src, bgr, COLOR_BGRA2BGR);
        // 全黑画布，仅复制有效区域像素
        Mat image = Mat.zeros(bgr.size(), bgr.type()).asMat();
        bgr.copyTo(image, mask);
        // 释放中间矩阵
        release(alpha);
        release(bgr);
        // image：BGR 图，alpha ≤ 252 的区域为全黑
        // mask：单通道蒙版，alpha > 252 → 255，其余 → 0
        // offsetX / offsetY 均为 0，保持原模板大小
        return new PreparedTemplate(image, mask, 0, 0);
    }

    public static Mat toBgr(Mat src) {
        if (isInvalid(src)) {
            return new Mat();
        }
        Mat dst = new Mat();
        if (src.channels() == 4) {
            cvtColor(src, dst, COLOR_BGRA2BGR);
        } else if (src.channels() == 1) {
            cvtColor(src, dst, COLOR_GRAY2BGR);
        } else {
            dst = src.clone();
        }
        return dst;
    }

    // ═══════════════════════════════════════════════
    //  Mat 生命周期
    // ═══════════════════════════════════════════════

    /**
     * 检查 Mat 是否无效（null / 空 / 未正确加载）。
     *
     * <p>OpenCV 的 {@code imread} 在文件不存在时不抛异常，
     * 而是返回一个 {@code empty()} 的 Mat。
     */
    public static boolean isInvalid(Mat m) {
        return m == null || m.isNull() || m.empty();
    }

    /**
     * 安全释放 Mat 的原生内存。
     *
     * <p>OpenCV Mat 在堆外分配内存（native heap），GC 无法自动回收，
     * 必须手动调用 {@code release()} 释放。
     * 此方法对 null 和已释放的 Mat 安全。
     */
    public static void release(Mat m) {
        if (m != null && !m.isNull()) m.release();
    }

    // ═══════════════════════════════════════════════
    //  路径工具
    // ═══════════════════════════════════════════════

    /**
     * 从完整路径中提取文件名（去掉目录部分）。
     *
     * @param path 路径，如 {@code templates/icons/sanhua.png}
     * @return 纯文件名，如 {@code sanhua.png}
     */
    public static String shortName(String path) {
        int i = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
        return i >= 0 ? path.substring(i + 1) : path;
    }
}
