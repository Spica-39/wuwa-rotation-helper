package com.wuwa.vision.recognition;

import com.wuwa.vision.recognition.model.HueDistribution;
import org.bytedeco.opencv.opencv_core.Mat;

import java.io.File;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

import static org.bytedeco.opencv.global.opencv_core.*;
import static org.bytedeco.opencv.global.opencv_imgcodecs.imwrite;
import static org.bytedeco.opencv.global.opencv_imgproc.COLOR_BGR2HSV;
import static org.bytedeco.opencv.global.opencv_imgproc.cvtColor;

/**
 * HSV 统计计算器。
 *
 * <p>从 BGR 图像 + mask 中提取有效像素，计算：
 * <ul>
 *   <li>S/V 线性均值和标准差（OpenCV meanStdDev）</li>
 *   <li>H 通道直方图（180 bin，用于峰值检测）</li>
 * </ul>
 *
 * <h3>处理流程</h3>
 * <pre>
 *   borderRegion + ringColorMask
 *     → bitwise_and 扣出圆环图像
 *       → cvtColor 转 HSV
 *         → S/V: meanStdDev + mask
 *         → H: 逐像素构建 180 bin 直方图
 * </pre>
 */
public final class HSVStatisticsCalculator {

    private HSVStatisticsCalculator() {
        // 工具类，禁止实例化
    }

    /**
     * 计算 BGR 图像在 mask 区域内的 HSV 统计信息。
     *
     * @param sceneCutAndExpandBorder BGR 格式的图像区域
     * @param ringColorMask           单通道 mask，255=参与统计，0=忽略
     * @return HSV 统计结果；若无有效像素则返回全零结果
     */
    public static HSVStatistics calculate(Mat sceneCutAndExpandBorder, Mat ringColorMask) {
        // 扣出圆环图像（mask 外的像素变黑）
        Mat ringColorMat = new Mat();
        bitwise_and(sceneCutAndExpandBorder, sceneCutAndExpandBorder, ringColorMat, ringColorMask);
        debugSaveMat(ringColorMat, "ringColorMat", "ringColorMat", "");

        try {
            return computeStatistics(ringColorMat, ringColorMask);
        } finally {
            MatHelper.release(ringColorMat);
        }
    }

    private static void debugSaveMat(Mat mat, String prefix, String suffix, String name) {
        try {
            String dir = "debug-output";
            new File(dir).mkdirs();

            String timestamp = LocalDateTime.now().format(
                    DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"));
            String fileName = String.format("%s/%s_%s_%s.png",
                    dir, prefix, suffix, timestamp);

            imwrite(fileName, mat);
        } catch (Exception e) {
            // ignore
        }
    }

    /**
     * 核心统计计算。
     *
     * @param ringColorMat  已应用 mask 的 BGR 图像（mask 外区域为黑色）
     * @param ringColorMask 单通道 mask
     */
    private static HSVStatistics computeStatistics(Mat ringColorMat, Mat ringColorMask) {
        // 转 HSV
        Mat hsv = new Mat();
        cvtColor(ringColorMat, hsv, COLOR_BGR2HSV);

        try {
            // S/V 用 OpenCV 的 meanStdDev 直接算
            Mat mean = new Mat();
            Mat stddev = new Mat();
            meanStdDev(hsv, mean, stddev, ringColorMask);

            // meanStdDev 返回 1×1 CV_64FC3 Mat，字节偏移:
            // 0~7: H, 8~15: S, 16~23: V
            double meanS = mean.ptr(0).getDouble(8);
            double meanV = mean.ptr(0).getDouble(16);
            double stdS = stddev.ptr(0).getDouble(8);
            double stdV = stddev.ptr(0).getDouble(16);

            MatHelper.release(mean);
            MatHelper.release(stddev);

            // 构建 H 通道直方图（180 bin）
            int[] hHist = new int[180];
            int totalPixels = 0;
            int rows = hsv.rows();
            int cols = hsv.cols();

            for (int y = 0; y < rows; y++) {
                for (int x = 0; x < cols; x++) {
                    if (ringColorMask.ptr(y, x).get() == 0) {
                        continue;
                    }
                    int h = hsv.ptr(y, x).get(0) & 0xFF;
                    hHist[h]++;
                    totalPixels++;
                }
            }

            if (totalPixels == 0) {
                return new HSVStatistics(0, 0, 0, 0, 0, null);
            }

            HueDistribution dist = new HueDistribution(hHist, totalPixels, meanS, meanV);
            return new HSVStatistics(meanS, stdS, meanV, stdV, totalPixels, dist);
        } finally {
            MatHelper.release(hsv);
        }
    }
}
