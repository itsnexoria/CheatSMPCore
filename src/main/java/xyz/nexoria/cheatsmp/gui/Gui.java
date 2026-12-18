package xyz.nexoria.cheatsmp.gui;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.jetbrains.annotations.NotNull;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.util.Text;

import java.util.*;
import java.util.function.Consumer;

/** Shared look and click handling. Pages only display; nothing can be taken out of them. */
public final class Gui implements Listener {
    public static final class Page implements InventoryHolder {
        private final Map<Integer, Consumer<ClickType>> actions = new HashMap<>();
        private Inventory inventory;
        private boolean framed = true;
        @Override public @NotNull Inventory getInventory() { return inventory; }

        public void set(int slot, ItemStack stack) {
            inventory.setItem(slot, stack);
        }

        public void button(int slot, ItemStack stack, Consumer<ClickType> action) {
            hint(stack);
            set(slot, stack);
            actions.put(slot, action);
        }
    }

    private final CheatSMPPlugin plugin;

    public Gui(CheatSMPPlugin plugin) {
        this.plugin = plugin;
    }

    private static Component line(String mini) {
        return MiniMessage.miniMessage().deserialize(mini).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    /** Name and tooltip lines are MiniMessage. */
    public static ItemStack icon(Material material, String name, String... lore) {
        return style(new ItemStack(material), name, Arrays.asList(lore));
    }

    public static ItemStack style(ItemStack stack, String name, List<String> lore) {
        ItemMeta meta = stack.getItemMeta();
        meta.displayName(line(name));
        meta.lore(lore.stream().map(l -> line("<gray>" + l)).toList());
        meta.addItemFlags(ItemFlag.values());
        stack.setItemMeta(meta);
        return stack;
    }

    public static Component title(CheatSMPPlugin plugin, String name) {
        String image = titleImage(name);
        if (image != null) return Component.text(image);
        return MiniMessage.miniMessage().deserialize(plugin.cfg("menus").getString("title-prefix", "") + "<dark_gray>" + name);
    }

    private static String titleImage(String name) {
        return switch (name.toLowerCase(Locale.ROOT)) {
            case "main menu" -> "\uE127";
            case "random teleport" -> "\uE128";
            case "rewards" -> "\uE129";
            default -> null;
        };
    }

    /** Uses an ItemsAdder item for artwork when the server has loaded the matching pack content. */
    public static ItemStack customIcon(String id, Material fallback, String name, String... lore) {
        ItemStack base = null;
        try {
            Class<?> customStack = Class.forName("dev.lone.itemsadder.api.CustomStack");
            Object custom = customStack.getMethod("getInstance", String.class).invoke(null, "cheatsmp_guis:" + id);
            if (custom != null) base = (ItemStack) customStack.getMethod("getItemStack").invoke(custom);
        } catch (ReflectiveOperationException | LinkageError ignored) {
            // Keep menus usable when ItemsAdder is unavailable or the content has not loaded yet.
        }
        if (base != null) {
            int model = switch (id) {
                case "menu_duels" -> 11000;
                case "menu_bounties" -> 11001;
                case "menu_events" -> 11002;
                case "menu_tournaments" -> 11003;
                case "menu_shop" -> 11004;
                case "menu_orders" -> 11005;
                case "menu_contracts" -> 11006;
                case "menu_coinflip" -> 11007;
                case "menu_quests" -> 11008;
                case "menu_battlepass" -> 11009;
                case "menu_titles" -> 11010;
                case "menu_leaderboards" -> 11011;
                case "menu_teams" -> 11012;
                case "menu_allies" -> 11013;
                case "menu_homes" -> 11014;
                case "menu_rtp" -> 11015;
                default -> -1;
            };
            if (model >= 0) {
                var meta = base.getItemMeta();
                meta.setCustomModelData(model);
                base.setItemMeta(meta);
            }
        }
        return style(base == null ? new ItemStack(fallback) : base.clone(), name, Arrays.asList(lore));
    }

    /** Adds the click line to a button's tooltip, unless it already has one. */
    public static ItemStack hint(ItemStack stack) {
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) return stack;
        List<Component> lore = meta.lore() == null ? new ArrayList<>() : new ArrayList<>(meta.lore());
        PlainTextComponentSerializer plain = PlainTextComponentSerializer.plainText();
        if (lore.stream().anyMatch(l -> plain.serialize(l).contains("\u25b8"))) return stack;
        if (!lore.isEmpty()) lore.add(Component.empty());
        lore.add(line("<yellow>\u25b8 Click"));
        meta.lore(lore);
        stack.setItemMeta(meta);
        return stack;
    }

    public static ItemStack back() {
        return icon(Material.ARROW, "<red>\u00ab Back", "Return to the previous menu");
    }

    public static ItemStack previous() {
        return icon(Material.SPECTRAL_ARROW, "<yellow>\u2039 Previous page");
    }

    public static ItemStack next() {
        return icon(Material.SPECTRAL_ARROW, "<yellow>Next page \u203a");
    }

    private static ItemStack pane(CheatSMPPlugin plugin, String key, String fallback) {
        String name = plugin.cfg("menus").getString(key, fallback);
        Material material = name == null || name.isBlank() ? null : Material.matchMaterial(name);
        if (material == null || !material.isItem() || material.isAir()) return null;
        ItemStack pane = new ItemStack(material);
        ItemMeta meta = pane.getItemMeta();
        meta.setHideTooltip(true);
        pane.setItemMeta(meta);
        return pane;
    }

    /**
     * Dresses the empty slots in a range: an outer ring, accent corners and a dark inside.
     * menus.yml: ring, corner and fill (leave one empty to skip it).
     */
    public static void frame(CheatSMPPlugin plugin, Inventory inv, int from, int to) {
        ItemStack ring = pane(plugin, "ring", "GRAY_STAINED_GLASS_PANE");
        ItemStack corner = pane(plugin, "corner", "RED_STAINED_GLASS_PANE");
        ItemStack fill = pane(plugin, "fill", "BLACK_STAINED_GLASS_PANE");
        int rows = inv.getSize() / 9;
        for (int i = from; i < to && i < inv.getSize(); i++) {
            if (inv.getItem(i) != null) continue;
            int row = i / 9, column = i % 9;
            boolean edgeRow = row == 0 || row == rows - 1, edgeColumn = column == 0 || column == 8;
            ItemStack stack = edgeRow && edgeColumn && corner != null ? corner : edgeRow || edgeColumn ? ring : fill;
            if (stack != null) inv.setItem(i, stack);
        }
    }

    public static String bar(long value, long goal) {
        int filled = goal <= 0 ? 20 : (int) Math.max(0, Math.min(20, value * 20 / goal));
        int percent = goal <= 0 ? 100 : (int) Math.max(0, Math.min(100, value * 100 / goal));
        return "<green>" + "|".repeat(filled) + "<dark_gray>" + "|".repeat(20 - filled) + " <white>" + percent + "%";
    }

    public Page page(String title, int rows) {
        Page page = new Page();
        page.framed = titleImage(title) == null;
        page.inventory = Bukkit.createInventory(page, rows * 9, title(plugin, title));
        return page;
    }

    public void show(Player p, Page page) {
        if (page.framed) frame(plugin, page.inventory, 0, page.inventory.getSize());
        p.openInventory(page.inventory);
    }

    public void closeAll() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.getOpenInventory().getTopInventory().getHolder(false) instanceof Page) p.closeInventory();
        }
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder(false) instanceof Page page)) return;
        e.setCancelled(true);
        var action = e.getClickedInventory() == e.getView().getTopInventory() ? page.actions.get(e.getSlot()) : null;
        ClickType click = e.getClick();
        if (action == null || (!click.isLeftClick() && !click.isRightClick())) return;
        Player p = (Player) e.getWhoClicked();
        // inventories must not be opened or closed inside the click event
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!p.isOnline() || p.getOpenInventory().getTopInventory().getHolder(false) != page) return;
            Text.sound(plugin, p, "click");
            action.accept(click);
        });
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder(false) instanceof Page) e.setCancelled(true);
    }
}
