package net.minecraft.client;
import com.mojang.blaze3d.pipeline.RenderTarget;
public class Screenshot implements AutoCloseable {
    public static Screenshot takeScreenshot(RenderTarget target) {return new Screenshot();}
    public int getWidth() {return 2;}
    public int getHeight() {return 1;}
    public int[] getPixelsRGBA() {return new int[]{255, 0xff0000};}
    public void close() {}
}
