import java.io.BufferedReader;
import java.io.InputStreamReader;

public class Launcher {
    public static void main(String[] args) throws Exception {
        BufferedReader reader = new BufferedReader(new InputStreamReader(System.in));
        if (!"load".equals(reader.readLine())) {
            throw new AssertionError("Expected load signal");
        }
        Class<?> mc = Class.forName("net.minecraft.client.Minecraft");
        mc.getMethod("main", String[].class).invoke(null, (Object) new String[0]);
    }
}
