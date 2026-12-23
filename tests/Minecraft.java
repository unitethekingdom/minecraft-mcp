package net.minecraft.client;
import com.mojang.blaze3d.pipeline.RenderTarget;
import java.util.concurrent.*;

public class Minecraft implements Executor {
    static final Minecraft INSTANCE = new Minecraft();
    final BlockingQueue<Runnable> queue = new LinkedBlockingQueue<>();
    public Minecraft player = this;
    public static Minecraft getInstance() {return INSTANCE;}
    public void execute(Runnable r) {queue.add(r);}
    public Minecraft getConnection() {return this;}
    public double getX() {return -1.25;}
    public double getY() {return 64;}
    public double getZ() {return 2;}
    public float getYRot() {return 90;}
    public float getXRot() {return 0;}
    public RenderTarget getMainRenderTarget() {return new RenderTarget();}
    public void sendCommand(String command) {
        if (!Thread.currentThread().getName().equals("main")) throw new AssertionError();
        System.out.println(command);
    }
    public static void main(String[] args) throws Exception {
        while (true) INSTANCE.queue.take().run();
    }
}
