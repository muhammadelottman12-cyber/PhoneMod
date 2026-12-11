package dev.minephone;

import com.google.gson.*;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.*;
import net.minecraft.text.Text;
import java.util.*;

public class PhoneScreen extends Screen {
    private static final int W = 150;
    private String chat;
    private TextFieldWidget input;
    private int x, y, h, seen;

    PhoneScreen() { super(Text.literal("MinePhone")); }

    @Override protected void init() {
        h = Math.min(260, height - 16); x = width - W - 20; y = (height - h) / 2;
        String draft = input == null ? "" : input.getText();
        clearChildren();
        input = new TextFieldWidget(textRenderer, x + 8, y + h - 28, W - 16, 18, Text.literal("input"));
        input.setMaxLength(500); input.setText(draft);
        if (MinePhone.token == null) { button("Connect", y + 50, MinePhone::connect); return; }
        addDrawableChild(input); setInitialFocus(input);
        if (chat != null) { button("< Back", y + 30, () -> { chat = null; clearAndInit(); }); return; }
        int row = y + 30;
        for (JsonElement e : MinePhone.contacts) {
            if (row > y + h - 70) break;
            String name = e.getAsJsonObject().get("name").getAsString();
            String state = e.getAsJsonObject().get("state").getAsString();
            String label = state.equals("accepted") ? name : state.equals("incoming") ? "Accept " + name : name + " (sent)";
            button(label, row, () -> {
                if (state.equals("accepted")) { chat = name; clearAndInit(); }
                else if (state.equals("incoming")) post("/contacts", MinePhone.json("name", name));
            });
            row += 22;
        }
    }

    private void button(String label, int by, Runnable r) {
        addDrawableChild(ButtonWidget.builder(Text.literal(label), b -> r.run()).dimensions(x + 8, by, W - 16, 20).build());
    }

    private void post(String path, JsonObject body) {
        MinePhone.call(path, body).thenAccept(o -> client.execute(MinePhone::sync)).exceptionally(MinePhone::fail);
    }

    @Override public boolean keyPressed(net.minecraft.client.input.KeyInput event) {
        int key = event.key();
        if ((key == 257 || key == 335) && MinePhone.token != null && !input.getText().isBlank()) {
            JsonObject body = MinePhone.json("name", chat != null ? chat : input.getText().trim());
            if (chat != null) body.addProperty("text", input.getText());
            post(chat != null ? "/messages" : "/contacts", body);
            input.setText("");
            return true;
        }
        return super.keyPressed(event);
    }

    @Override public void tick() {
        int now = MinePhone.contacts.hashCode() + (MinePhone.token == null ? 0 : 1);
        if (now != seen) { seen = now; clearAndInit(); }
    }

    @Override public void renderBackground(DrawContext c, int mx, int my, float d) {}
    @Override public boolean shouldPause() { return false; }

    @Override public void render(DrawContext c, int mx, int my, float d) {
        c.fill(x - 5, y - 8, x + W + 5, y + h + 8, 0xFF101014);
        c.fill(x, y, x + W, y + h, 0xFF1E2A3A);
        c.drawTextWithShadow(textRenderer, chat != null ? chat : "MinePhone", x + 8, y + 6, 0xFFFFFFFF);
        c.drawTextWithShadow(textRenderer, textRenderer.trimToWidth(MinePhone.status, W - 16), x + 8, y + 18, 0xFF9FD0FF);
        if (chat != null) {
            int bottom = y + h - 34;
            for (int i = MinePhone.messages.size() - 1; i >= 0 && bottom > y + 62; i--) {
                JsonObject m = MinePhone.messages.get(i);
                boolean theirs = m.get("from").getAsString().equals(chat);
                if (!theirs && !m.get("to").getAsString().equals(chat)) continue;
                var lines = textRenderer.wrapLines(Text.literal((theirs ? "" : "You: ") + m.get("text").getAsString()), W - 16);
                bottom -= lines.size() * 10 + 4;
                for (int n = 0; n < lines.size(); n++)
                    if (bottom + n * 10 > y + 52) c.drawTextWithShadow(textRenderer, lines.get(n), x + 8, bottom + n * 10, theirs ? 0xFFFFFFFF : 0xFF8CF0A0);
            }
        } else if (MinePhone.token != null) {
            c.drawTextWithShadow(textRenderer, "Add: type name + Enter", x + 8, y + h - 40, 0xFFAAAAAA);
        }
        super.render(c, mx, my, d);
    }
}
