package dev.minephone;

import com.google.gson.*;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import org.lwjgl.glfw.GLFW;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;

public class MinePhone implements ClientModInitializer {
    static final List<JsonObject> messages = new ArrayList<>();
    static JsonArray contacts = new JsonArray();
    static String status = "Press Connect";
    static String token;
    private static String base = "http://127.0.0.1:8080";
    private static long lastId;
    private static int ticks;
    private static boolean syncing;
    private static final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();

    @Override public void onInitializeClient() {
        try {
            Path p = FabricLoader.getInstance().getConfigDir().resolve("minephone.txt");
            if (Files.exists(p)) base = Files.readString(p).trim(); else Files.writeString(p, base);
        } catch (Exception e) { status = "Config unreadable"; }
        KeyBinding key = KeyBindingHelper.registerKeyBinding(new KeyBinding("Open phone", GLFW.GLFW_KEY_M,
            KeyBinding.Category.create(net.minecraft.util.Identifier.of("minephone", "main"))));
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            while (key.wasPressed()) mc.setScreen(new PhoneScreen());
            if (token != null && ++ticks % 60 == 0) sync();
        });
    }

    static CompletableFuture<JsonObject> call(String path, JsonObject body) {
        URI uri = URI.create(base + path);
        boolean local = "127.0.0.1".equals(uri.getHost()) || "localhost".equals(uri.getHost());
        if (!"https".equals(uri.getScheme()) && !local)
            return CompletableFuture.failedFuture(new IllegalStateException("Backend must use https"));
        HttpRequest.Builder r = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(15));
        if (token != null) r.header("Authorization", "Bearer " + token);
        if (body != null) r.POST(HttpRequest.BodyPublishers.ofString(body.toString()));
        return http.sendAsync(r.build(), HttpResponse.BodyHandlers.ofString()).thenApply(res -> {
            JsonObject o = JsonParser.parseString(res.body()).getAsJsonObject();
            if (o.has("error")) throw new IllegalStateException(o.get("error").getAsString());
            return o;
        });
    }

    static JsonObject json(String k, String v) { JsonObject o = new JsonObject(); o.addProperty(k, v); return o; }

    static Void fail(Throwable e) {
        Throwable c = e.getCause() != null ? e.getCause() : e;
        MinecraftClient.getInstance().execute(() -> status = c.getMessage() != null ? c.getMessage() : "Cannot reach backend");
        return null;
    }

    /** Proves account ownership with Mojang's join handshake. The access token never goes to our backend. */
    static void connect() {
        MinecraftClient mc = MinecraftClient.getInstance();
        status = "Connecting...";
        call("/auth/start", json("name", mc.getSession().getUsername())).thenCompose(o -> {
            String sid = o.get("serverId").getAsString();
            try { mc.getApiServices().sessionService().joinServer(mc.getSession().getUuidOrNull(), mc.getSession().getAccessToken(), sid); }
            catch (Exception e) { throw new IllegalStateException("Mojang sign-in failed"); }
            return call("/auth/finish", json("serverId", sid));
        }).thenAccept(o -> mc.execute(() -> {
            token = o.get("token").getAsString(); messages.clear(); lastId = 0; status = "Online"; sync();
        })).exceptionally(MinePhone::fail);
    }

    static void sync() {
        if (syncing) return;
        syncing = true;
        MinecraftClient mc = MinecraftClient.getInstance();
        call("/sync?after=" + lastId, null).whenComplete((o, e) -> mc.execute(() -> {
            syncing = false;
            if (e != null) { fail(e); return; }
            contacts = o.getAsJsonArray("contacts");
            for (JsonElement x : o.getAsJsonArray("messages")) {
                JsonObject m = x.getAsJsonObject();
                lastId = m.get("id").getAsLong();
                messages.add(m);
            }
            status = "Online";
        }));
    }
}
