package me.ryanhamshire.GPFlags.util;

import me.ryanhamshire.GPFlags.GPFlags;
import me.ryanhamshire.GPFlags.GPFlagsConfig;
import me.ryanhamshire.GPFlags.Messages;
import me.ryanhamshire.GPFlags.hooks.PlaceholderApiHook;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.bukkit.ChatColor.COLOR_CHAR;

public class MessagingUtil {

    /**
     * Send a {@link Messages Message} to a player, or console if player is null
     *
     * @param receiver  Player to send message to, or null if to console
     * @param color     Color of message
     * @param messageID Message to send
     * @param args      Message parameters
     */
    public static void sendMessage(@Nullable CommandSender receiver, String color, Messages messageID, String... args) {
        String message = GPFlags.getInstance().getFlagsDataStore().getMessage(messageID, args);
        if (message.isEmpty()) return;
        sendMessage(receiver, color + message);
    }

    public static void sendMessage(@Nullable CommandSender receiver, @NotNull String message) {
        if (message.isEmpty()) return;
        if (!(receiver instanceof Player)) {
            logToConsole(message);
            return;
        }
        Player player = (Player) receiver;
        try {
            message = PlaceholderApiHook.addPlaceholders(player, message);
        } catch (Throwable ignored) {}
        message = message.replace(COLOR_CHAR, '&');
        Component component = MiniMessage.miniMessage().deserialize(message);
        GPFlags.getInstance().getAdventure().player(player).sendMessage(component);
    }

    private static void logToConsole(String message) {
        String stripped = MiniMessage.miniMessage().stripTags(message);
        GPFlags.getInstance().getLogger().info(stripped);
    }

    public static void sendActionbar(Player player, String message) {
        try {
            message = PlaceholderApiHook.addPlaceholders(player, message);
        } catch (Throwable ignored) {}
        message = message.replace(COLOR_CHAR, '&');
        Component component = MiniMessage.miniMessage().deserialize(message);
        GPFlags.getInstance().getAdventure().player(player).sendActionBar(component);
    }

    public static void logFlagCommands(String log) {
        if (GPFlagsConfig.LOG_ENTER_EXIT_COMMANDS) logToConsole(log);
    }

    /**
     * We used to use <#rrggbb> but minimessage converter wont recognize that as a chatcolor
     * This converts <#rrggbb> to &#rrggbb
     * @param string
     * @return
     */
    private static String convertOriginalHexColors(String string) {
        string = string.replace(COLOR_CHAR, '&');
        Pattern hexPattern2 = Pattern.compile("<#([A-Fa-f0-9]){6}>");
        Matcher matcher = hexPattern2.matcher(string);
        while (matcher.find()) {
            String hexColor = "&#" + matcher.group().substring(1, matcher.group().length() - 1);
            final String before = string.substring(0, matcher.start());
            final String after = string.substring(matcher.end());
            string = before + hexColor + after;
            matcher = hexPattern2.matcher(string);
        }
        return string;
    }

    private static final LegacyComponentSerializer AMPERSAND_HEX =
            LegacyComponentSerializer.builder().character('&').hexColors().build();

    public static String reserialize(String ampersandMessage) {
        ampersandMessage = convertOriginalHexColors(ampersandMessage);
        Component component = AMPERSAND_HEX.deserialize(ampersandMessage);
        return MiniMessage.miniMessage().serialize(component);
    }

    /**
     * Sends a message supporting hex codes (&#RRGGBB / <#RRGGBB>), legacy & colors,
     * EvergreenChat emojis (:cookie:, :shrug:, etc.), and MC 26.x sprites (:diamond:, :username:).
     */
    public static void sendRichMessage(@Nullable Player player, @NotNull String rawMessage) {
        if (player == null || rawMessage.isEmpty()) return;
        String processed = rawMessage;
        try {
            processed = PlaceholderApiHook.addPlaceholders(player, processed);
        } catch (Throwable ignored) {}
        processed = processed.replace(COLOR_CHAR, '&');

        // Try EvergreenChat's Emojis + FormatUtil + SpriteUtil via Paper's native Component API
        try {
            Class<?> chatClass = Class.forName("ever.green.Chat");
            Object chatInst = chatClass.getMethod("getInstance").invoke(null);
            if (chatInst != null) {
                Object emojiMgr = chatClass.getMethod("getEmojiManager").invoke(chatInst);
                if (emojiMgr != null) {
                    Object withEmojis = emojiMgr.getClass().getMethod("plain", String.class).invoke(emojiMgr, processed);
                    if (withEmojis instanceof String) {
                        processed = (String) withEmojis;
                    }
                }
            }
            Class<?> formatUtil = Class.forName("ever.green.util.FormatUtil");
            Object paperComp = formatUtil.getMethod("format", String.class).invoke(null, processed);

            Class<?> spriteUtil = Class.forName("ever.green.util.SpriteUtil");
            Class<?> paperCompClass = Class.forName("net.kyori.adventure.text.Component");
            paperComp = spriteUtil.getMethod("applySprites", paperCompClass, int.class).invoke(null, paperComp, 6);

            player.getClass().getMethod("sendMessage", paperCompClass).invoke(player, paperComp);
            return;
        } catch (Throwable ignored) {
            // Fall back to GPFlags's bundled Adventure + hex serializer
        }

        String converted = reserialize(processed);
        sendMessage(player, converted);
    }
}
