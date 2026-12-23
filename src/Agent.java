package minecraftmcp;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.InvocationTargetException;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageOutputStream;

public final class Agent {
    private static final String MC = "net.minecraft.client.Minecraft";
    private static volatile Instrumentation instrumentation;
    private static volatile Class<?> cachedClient;
    private static volatile McpServer mcpServer;

    public static void premain(String args, Instrumentation inst) {
        instrumentation = inst;
        Config config = Config.parse(args);
        if (config == null) {
            return;
        }
        try {
            McpServer server = new McpServer(config.port(), config.token(), Agent::callTool);
            server.start();
            mcpServer = server;
        } catch (Exception e) {
            System.err.println("[minecraft-mcp] Failed to start MCP server on 127.0.0.1:" + config.port() + ": " + e);
        }
    }

    private static Class<?> resolveClient() {
        Class<?> client = cachedClient;
        if (client != null) {
            return client;
        }
        Instrumentation inst = instrumentation;
        if (inst == null) {
            return null;
        }
        for (Class<?> type : inst.getAllLoadedClasses()) {
            if (MC.equals(type.getName())) {
                cachedClient = type;
                return type;
            }
        }
        return null;
    }

    private static Map<String, Object> callTool(String name, Map<String, Object> args) throws Exception {
        String request;
        if ("command".equals(name)) {
            if (args.size() != 1 || !(args.get("command") instanceof String cmd)) {
                throw new IllegalArgumentException("Expected command string");
            }
            if (!cmd.startsWith("/") || cmd.length() > 257) {
                throw new IllegalArgumentException("Use /command with at most 256 characters after /");
            }
            request = cmd;
        } else if (("position".equals(name) || "screenshot".equals(name)) && args.isEmpty()) {
            request = name;
        } else {
            throw new IllegalArgumentException("Unknown tool or invalid arguments");
        }

        try {
            Object value = dispatch(request);
            Map<String, Object> item = new LinkedHashMap<>();
            if (value instanceof Frame frame) {
                item.put("type", "image");
                item.put("mimeType", "image/png");
                item.put("data", Base64.getEncoder().encodeToString(frame.png()));
            } else {
                item.put("type", "text");
                item.put("text", value.toString());
            }
            return item;
        } catch (Exception | LinkageError e) {
            Throwable cause = e;
            while ((cause instanceof ExecutionException || cause instanceof InvocationTargetException)
                    && cause.getCause() != null) {
                cause = cause.getCause();
            }
            if (cause instanceof Exception ex) {
                throw ex;
            }
            throw new RuntimeException(cause.toString(), cause);
        }
    }

    private static Object read(Object obj, String name) throws Exception {
        return obj.getClass().getMethod(name).invoke(obj);
    }

    private static Object dispatch(String request) throws Exception {
        Class<?> client = resolveClient();
        if (client == null) {
            throw new IllegalStateException("Minecraft is starting");
        }
        Object game = client.getMethod("getInstance").invoke(null);
        if (game == null) {
            throw new IllegalStateException("Minecraft is starting");
        }
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        FutureTask<Object> task = new FutureTask<>(() -> {
            if (System.nanoTime() > deadline) {
                throw new TimeoutException("Game thread busy");
            }
            if ("screenshot".equals(request)) {
                return capture(game);
            }
            Object player = client.getField("player").get(game);
            Object connection = read(game, "getConnection");
            if (player == null || connection == null) {
                throw new IllegalStateException("Join a world first");
            }
            if ("position".equals(request)) {
                return "x=" + read(player, "getX") + " y=" + read(player, "getY") + " z=" + read(player, "getZ")
                        + " yaw=" + read(player, "getYRot") + " pitch=" + read(player, "getXRot");
            }
            if (!request.startsWith("/")) {
                throw new IllegalArgumentException("Expected /command");
            }
            String command = request.substring(1);
            if (command.isBlank() || command.startsWith("/") || command.length() > 256
                    || command.chars().anyMatch(c -> Character.isISOControl(c) || c == 167)) {
                throw new IllegalArgumentException("Invalid command");
            }
            connection.getClass().getMethod("sendCommand", String.class).invoke(connection, command);
            return "Sent as player. Server execution unconfirmed.";
        });
        ((Executor) game).execute(task);
        try {
            return task.get(6, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            task.cancel(false);
            throw new TimeoutException("Game thread timeout. Check before retrying.");
        }
    }

    private static Frame capture(Object game) throws Exception {
        ClassLoader loader = game.getClass().getClassLoader();
        Class<?> screenshot = loader.loadClass("net.minecraft.client.Screenshot");
        Class<?> target = loader.loadClass("com.mojang.blaze3d.pipeline.RenderTarget");
        try (AutoCloseable image = (AutoCloseable) screenshot.getMethod("takeScreenshot", target)
                .invoke(null, read(game, "getMainRenderTarget"))) {
            return new Frame(
                    (int) read(image, "getWidth"),
                    (int) read(image, "getHeight"),
                    (int[]) read(image, "getPixelsRGBA"));
        }
    }

    private record Frame(int width, int height, int[] pixels) {
        byte[] png() throws IOException {
            // NativeImage stores ABGR. Ignore framebuffer alpha for an opaque screenshot.
            for (int i = 0; i < pixels.length; i++) {
                int p = pixels[i];
                pixels[i] = (p & 255) << 16 | (p & 0xff00) | ((p >>> 16) & 255);
            }
            BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
            image.setRGB(0, 0, width, height, pixels, 0, width);
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (var stream = new MemoryCacheImageOutputStream(bytes)) {
                if (!ImageIO.write(image, "png", stream)) {
                    throw new IOException("PNG writer missing");
                }
            }
            return bytes.toByteArray();
        }
    }

    private record Config(int port, String token) {
        static Config parse(String args) {
            String portRaw = firstNonBlank(
                    System.getProperty("minecraft.mcp.port"),
                    System.getenv("MINECRAFT_MCP_PORT"));
            String token = firstNonBlank(
                    System.getProperty("minecraft.mcp.token"),
                    System.getenv("MINECRAFT_MCP_TOKEN"));

            if (args != null && !args.isBlank()) {
                for (String entry : args.split("[,;]")) {
                    String part = entry.trim();
                    if (part.isEmpty()) {
                        continue;
                    }
                    int eq = part.indexOf('=');
                    if (eq < 0) {
                        portRaw = part;
                    } else {
                        String key = part.substring(0, eq).trim();
                        String value = part.substring(eq + 1).trim();
                        switch (key) {
                            case "port" -> portRaw = value;
                            case "token" -> token = value.isEmpty() ? null : value;
                            default -> System.err.println("[minecraft-mcp] Ignoring unknown agent option: " + key);
                        }
                    }
                }
            }

            int port = McpServer.DEFAULT_PORT;
            if (portRaw != null) {
                try {
                    port = Integer.parseInt(portRaw.trim());
                    if (port < 0 || port > 65535) {
                        throw new NumberFormatException("out of range");
                    }
                } catch (NumberFormatException e) {
                    System.err.println("[minecraft-mcp] Invalid MCP port: " + portRaw);
                    return null;
                }
            }
            return new Config(port, token);
        }

        private static String firstNonBlank(String a, String b) {
            if (a != null && !a.isBlank()) {
                return a;
            }
            if (b != null && !b.isBlank()) {
                return b;
            }
            return null;
        }
    }
}
