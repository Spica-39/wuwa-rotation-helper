package com.wuwa.vision.recognition;

import org.bytedeco.opencv.opencv_core.Mat;

import static com.wuwa.vision.recognition.MatHelper.isInvalid;

/**
 * 模板预处理结果 —— 裁切后的 BGR 图像 + alpha mask + 偏移量。
 *
 * <p>构造器为包级私有，只能通过 {@link MatHelper#prepareTemplate(Mat)} 创建实例，
 * 确保模板始终经过正确的预处理流程。
 */
public final class PreparedTemplate {

    // 裁切后的 BGR 模板图矩阵
    private final Mat image;
    // 蒙版矩阵
    private final Mat mask;
    private final int offsetX;
    private final int offsetY;

    /**
     * 包级私有构造器，仅供 {@link MatHelper#prepareTemplate(Mat)} 调用。
     */
    PreparedTemplate(Mat image, Mat mask, int offsetX, int offsetY) {
        this.image = image;
        this.mask = mask;
        this.offsetX = offsetX;
        this.offsetY = offsetY;
    }

    public Mat getImage() {
        return image;
    }

    public Mat getMask() {
        return mask;
    }

    public boolean hasMask() {
        return !isInvalid(mask);
    }

    public int getOffsetX() {
        return offsetX;
    }

    public int getOffsetY() {
        return offsetY;
    }

    /**
     * 释放本模板持有的 native Mat 内存。
     */
    public void release() {
        MatHelper.release(image);
        MatHelper.release(mask);
    }
}
