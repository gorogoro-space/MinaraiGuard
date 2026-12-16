package space.gorogoro.minaraiguard;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.HashMap;
import java.util.Map;

/**
 * Java 版の人間確認の画面(27 マスのチェスト)。
 * 灰色の板ガラスで埋め、候補の色のブロックを置く。クリック・閉じる操作は CheckListener で受け取る。
 */
final class ChestPrompt {

    /**
     * 確認の画面の目印。どの出題の画面かと、各マスの候補を持つ。
     * PlugMan で読み込み直すと古い画面は別のクラスとして扱われるため、無効化時に必ず閉じる(HumanCheck.shutdown)
     */
    static final class Holder implements InventoryHolder {
        final long challengeId;
        final Map<Integer, HumanCheck.ColorChoice> slots = new HashMap<>();
        private Inventory inventory;

        Holder(long challengeId) {
            this.challengeId = challengeId;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    private final MinaraiGuard plugin;

    ChestPrompt(MinaraiGuard plugin) {
        this.plugin = plugin;
    }

    /** @param wrongLeft 不正解のあとなら残りの回数(画面のタイトルで知らせる。チャットは画面の後ろで見にくいため)、それ以外は 0 */
    void open(Player p, HumanCheck.Challenge c, int wrongLeft) {
        Messenger m = plugin.messenger();
        Component title = wrongLeft > 0
                ? m.renderFor(p, "check-gui-title-wrong", Placeholder.unparsed("color", c.answer().nameFor(p)),
                        Placeholder.unparsed("left", String.valueOf(wrongLeft)))
                : m.renderFor(p, "check-gui-title", Placeholder.unparsed("color", c.answer().nameFor(p)));
        Holder holder = new Holder(c.id());
        Inventory inv = Bukkit.createInventory(holder, HumanCheck.CHEST_SIZE, title == null ? Component.empty() : title);
        holder.inventory = inv;

        ItemStack filler = new ItemStack(Material.GRAY_STAINED_GLASS_PANE);
        ItemMeta fillerMeta = filler.getItemMeta();
        fillerMeta.setHideTooltip(true);
        filler.setItemMeta(fillerMeta);
        for (int i = 0; i < HumanCheck.CHEST_SIZE; i++) inv.setItem(i, filler);

        for (int i = 0; i < c.choices().size(); i++) {
            HumanCheck.ColorChoice choice = c.choices().get(i);
            int slot = c.slots().get(i);
            ItemStack item = new ItemStack(choice.material());
            ItemMeta meta = item.getItemMeta();
            Component name = m.renderFor(p, "check-item-name", Placeholder.unparsed("color", choice.nameFor(p)));
            meta.displayName((name == null ? Component.text(choice.nameFor(p)) : name)
                    .decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE));
            item.setItemMeta(meta);
            inv.setItem(slot, item);
            holder.slots.put(slot, choice);
        }
        p.openInventory(inv);
    }

    /** 確認の画面を開いていれば閉じる */
    static void closeIfOpen(Player p) {
        if (p.isOnline() && p.getOpenInventory().getTopInventory().getHolder(false) instanceof Holder) {
            p.closeInventory();
        }
    }
}
