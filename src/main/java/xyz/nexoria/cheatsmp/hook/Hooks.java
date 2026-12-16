package xyz.nexoria.cheatsmp.hook;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.RegisteredServiceProvider;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;

/** Optional dependencies. Vault classes are only touched when Vault is present. */
public final class Hooks {
    private final CheatSMPPlugin plugin;
    private Placeholders placeholders;
    private final HttpClient http = HttpClient.newHttpClient();

    public Hooks(CheatSMPPlugin plugin) {
        this.plugin = plugin;
        if (has("PlaceholderAPI") && plugin.enabled("placeholders")) {
            placeholders = new Placeholders(plugin);
            placeholders.register();
        }
        if (!hasEconomy()) plugin.getLogger().warning("No Vault economy found yet: money features are off until one registers");
    }

    private static boolean has(String name) {
        return Bukkit.getPluginManager().isPluginEnabled(name);
    }

    // looked up on demand so late-registering economy plugins work
    private Economy economy() {
        if (!has("Vault")) return null;
        RegisteredServiceProvider<Economy> provider = Bukkit.getServicesManager().getRegistration(Economy.class);
        return provider == null ? null : provider.getProvider();
    }

    public boolean hasEconomy() {
        return economy() != null;
    }

    public double balance(OfflinePlayer p) {
        return economy().getBalance(p);
    }

    public boolean withdraw(OfflinePlayer p, double amount) {
        boolean ok = economy().withdrawPlayer(p, amount).transactionSuccess();
        if (ok && plugin.ledger != null) plugin.ledger.record(p, -amount);
        return ok;
    }

    public void deposit(OfflinePlayer p, double amount) {
        Economy eco = economy();
        if (eco == null || !eco.depositPlayer(p, amount).transactionSuccess()) {
            plugin.getLogger().severe("PAYMENT FAILED, pay manually: " + p.getUniqueId() + " " + amount);
        } else if (plugin.ledger != null) {
            plugin.ledger.record(p, amount);
        }
    }

    public void discord(Component message) {
        if (!plugin.enabled("discord") || !plugin.cfg("config").getBoolean("discord-announcements")) return;
        String url = plugin.cfg("discord").getString("webhook-url", "");
        if (!url.isEmpty()) { embed(url, PlainTextComponentSerializer.plainText().serialize(message)); return; }
        if (!has("DiscordSRV")) return;
        try {
            Plugin srv = Bukkit.getPluginManager().getPlugin("DiscordSRV");
            Object channel = srv.getClass().getMethod("getMainTextChannel").invoke(srv);
            if (channel == null) return;
            Class<?> util = Class.forName("github.scarsz.discordsrv.util.DiscordUtil", true, srv.getClass().getClassLoader());
            String text = PlainTextComponentSerializer.plainText().serialize(message);
            for (var method : util.getMethods()) {
                if (method.getName().equals("queueMessage") && method.getParameterCount() == 2
                        && method.getParameterTypes()[1] == String.class && method.getParameterTypes()[0].isInstance(channel)) {
                    method.invoke(null, channel, text);
                    return;
                }
            }
        } catch (ReflectiveOperationException e) {
            plugin.debug("DiscordSRV announce failed: " + e);
        }
    }

    private void embed(String url, String text) {
        JsonObject embed = new JsonObject();
        embed.addProperty("description", text);
        embed.addProperty("color", 0xC0392B);
        JsonArray embeds = new JsonArray();
        embeds.add(embed);
        JsonObject body = new JsonObject();
        body.addProperty("username", plugin.cfg("discord").getString("username", "CheatSMP"));
        body.add("embeds", embeds);
        JsonObject mentions = new JsonObject();
        mentions.add("parse", new JsonArray()); // never ping anyone
        body.add("allowed_mentions", mentions);
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url)).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body.toString())).build();
            http.sendAsync(request, HttpResponse.BodyHandlers.discarding()).exceptionally(e -> { plugin.debug("Webhook failed: " + e); return null; });
        } catch (IllegalArgumentException e) {
            plugin.getLogger().warning("Invalid Discord webhook URL");
        }
    }

    public void close() {
        if (placeholders != null) placeholders.unregister();
    }
}
