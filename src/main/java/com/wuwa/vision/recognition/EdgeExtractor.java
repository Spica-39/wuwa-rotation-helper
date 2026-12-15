package com.wuwa.vision.recognition;

import org.bytedeco.opencv.opencv_core.Mat;
import org.bytedeco.opencv.opencv_core.Size;

import static org.bytedeco.opencv.global.opencv_imgproc.*;

/**
 * Canny 边缘检测工具类。
 *
 * <p>将彩色图像转换为二值边缘图，供模板匹配使用。
 * 边缘匹配只看形状轮廓，对颜色/亮度变化不敏感，
 * 适合角色头像、技能图标等可能因特效变色的元素。
 *
 * <h3>处理流程</h3>
 * <ol>
 *   <li><b>转灰度</b>（BGR/BGRA → GRAY）— 去掉颜色通道</li>
 *   <li><b>高斯模糊</b>（3×3 核）— 降噪</li>
 *   <li><b>Canny 边缘检测</b> — 双阈值算法提取轮廓</li>
 * </ol>
 *
 * <p>所有方法均为静态无状态方法，不依赖 Spring 容器。
 */
public final class EdgeExtractor {

    private EdgeExtractor() {
        // 工具类，禁止实例化
    }

    // ── Canny 边缘检测参数 ─────────────────────────

    /**
     * Canny 低阈值。低于此值的像素一定不是边缘。
     * 设得较低（40）以保留更多可能的边缘信息。
     */
    public static final double CANNY_LOW = 40;

    /**
     * Canny 高阈值。高于此值的像素一定是边缘。
     * 通常取低阈值的 3~4 倍。
     */
    public static final double CANNY_HIGH = 160;

    // ═══════════════════════════════════════════════
    //  边缘检测
    // ═══════════════════════════════════════════════

    /**
     * 图像 → Canny 边缘二值图。
     *
     * <p>返回值是一张<b>黑白二值图</b>：白色像素 = 边缘，黑色像素 = 平坦区域。
     * 后续 matchTemplate 在这张边缘图上运行，从而只比对轮廓形状。
     *
     * @param src 原始图像（BGR 3 通道 或 BGRA 4 通道）
     * @return 边缘二值图（单通道），调用方负责释放
     */
    public static Mat toEdges(Mat src) {
        // 输入的灰度图矩阵（去掉颜色，只保留亮度）
        Mat gray = new Mat();
        // 存放模糊处理后的矩阵（去掉噪点）
        Mat blur = new Mat();
        Mat edges = new Mat();
        int channels = src.channels();
        // 抹去 RGB 颜色，只留下明暗度，黑白图，即灰度图
        if (channels == 4) {
            // BGRA → 灰度
            cvtColor(src, gray, COLOR_BGRA2GRAY);
        } else if (channels == 3) {
            // BGR  → 灰度
            cvtColor(src, gray, COLOR_BGR2GRAY);
        } else {
            // 已经是灰度图，直接 clone
            gray = src.clone();
        }
        // 3×3 高斯核降噪，只是算法处理，将图片磨皮
        GaussianBlur(gray, blur, new Size(3, 3), 0);
        // 双阈值边缘提取，取出边缘，根据40和160的亮度来结合判断，计算出边缘图矩阵（轮廓图）
        Canny(blur, edges, CANNY_LOW, CANNY_HIGH);
        // 释放资源
        MatHelper.release(gray);
        MatHelper.release(blur);
        return edges;
    }

}
