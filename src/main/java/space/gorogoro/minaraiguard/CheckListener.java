package space.gorogoro.minaraiguard;

import io.papermc.paper.event.player.AsyncChatEvent;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDamageEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;

/**
 * 人間確認の画面の操作と、確認中の操作の制限。
 * どのイベントも、最初に「確認中か」(セット 1 回)を見て、対象でなければすぐ抜ける。
 * 制限は LOWEST で止めるので、見習い・スポーン保護の案内(ignoreCancelled のリスナー)は出ない。
 */
final class CheckListener implements Listener {

    private final MinaraiGuard plugin;

    CheckListener(MinaraiGuard plugin) {
        this.plugin = plugin;
    }

    private boolean checking(Player p) {
        return plugin.humanCheck().isChecking(p.getUniqueId());
    }

    // ---- 確認の画面(チェスト) ----

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder(false) instanceof ChestPrompt.Holder holder)) return;
        // アイテムを取り出せないよう、すべてのクリックを取り消す(シフトクリック・数字キーも含む)
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p)) return;
        // 板ガラスや自分のインベントリのクリックは、失敗に数えない
        if (e.getClickedInventory() != e.getView().getTopInventory()) return;
        HumanCheck.ColorChoice choice = holder.slots.get(e.getSlot());
        if (choice != null) plugin.humanCheck().answer(p, holder.challengeId, choice);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder(false) instanceof ChestPrompt.Holder) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onClose(InventoryCloseEvent e) {
        if (!(e.getInventory().getHolder(false) instanceof ChestPrompt.Holder holder)) return;
        if (!(e.getPlayer() instanceof Player p)) return;
        // 出し直し(OPEN_NEW)・合格時(PLUGIN)・ログアウト(DISCONNECT)は、開き直さない
        switch (e.getReason()) {
            case OPEN_NEW, PLUGIN, DISCONNECT -> {
                return;
            }
            default -> plugin.humanCheck().closed(p, holder.challengeId);
        }
    }

    // ---- 確認中の制限 ----

    @EventHandler(priority = EventPriority.LOWEST)
    public void onChat(AsyncChatEvent e) {
        // 非同期のスレッドから呼ばれる
        if (!checking(e.getPlayer())) return;
        e.setCancelled(true);
        plugin.humanCheck().actionBar(e.getPlayer(), "check-locked");
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        if (!checking(e.getPlayer())) return;
        e.setCancelled(true);
        plugin.humanCheck().actionBar(e.getPlayer(), "check-locked");
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onMove(PlayerMoveEvent e) {
        if (!e.hasChangedPosition() || !checking(e.getPlayer())) return;
        // 位置だけ戻し、視点の移動は許す
        Location to = e.getFrom().clone();
        to.setYaw(e.getTo().getYaw());
        to.setPitch(e.getTo().getPitch());
        e.setTo(to);
        plugin.humanCheck().notifyLocked(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onBreak(BlockBreakEvent e) {
        deny(e.getPlayer(), e);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDamageBlock(BlockDamageEvent e) {
        deny(e.getPlayer(), e);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlace(BlockPlaceEvent e) {
        deny(e.getPlayer(), e);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEvent e) {
        deny(e.getPlayer(), e);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteractEntity(PlayerInteractEntityEvent e) {
        deny(e.getPlayer(), e);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrop(PlayerDropItemEvent e) {
        deny(e.getPlayer(), e);
    }

    /** 確認中の人へのダメージと、確認中の人からの攻撃 */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onDamage(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player victim && checking(victim)) {
            e.setCancelled(true);
            return;
        }
        if (e instanceof EntityDamageByEntityEvent by) {
            Entity damager = by.getDamager();
            if (damager instanceof Player attacker && checking(attacker)) e.setCancelled(true);
        }
    }

    private void deny(Player p, Cancellable e) {
        if (!checking(p)) return;
        e.setCancelled(true);
        plugin.humanCheck().notifyLocked(p);
    }
}
