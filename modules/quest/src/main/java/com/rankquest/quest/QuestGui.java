package com.rankquest.quest;

import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * GUI /quest (chest 6 hang, mo tu server nen khong can mod client).
 * Hang 0: bo loc + nut "Dang lam" + dong. Hang 1..4: danh sach nhiem vu (click = nhan).
 */
public final class QuestGui {

    private static final int SLOT_ALL = 0;
    private static final int SLOT_EASY = 1;
    private static final int SLOT_NORMAL = 2;
    private static final int SLOT_HARD = 3;
    private static final int SLOT_ACTIVE = 5;
    private static final int SLOT_CLOSE = 8;
    private static final int FIRST_QUEST_SLOT = 9;
    private static final int LAST_QUEST_SLOT = 44;

    private QuestGui() {
    }

    private static QuestManager quests() {
        return RankQuestQuest.manager();
    }

    public static void openMain(ServerPlayer player, int filter) {
        openMain(player, filter, 1);
    }

    /** Danh sach nhiem vu co phan trang (36 o/trang, hang 0 la bo loc). */
    public static void openMain(ServerPlayer player, int filter, int page) {
        List<QuestManager.DailyEntry> all = quests().daily();
        java.util.Set<String> accepted = quests().acceptedToday(player.getName().getString());
        List<QuestManager.DailyEntry> shown = new ArrayList<>();
        int hidden = 0;
        int hideFrom = quests().hideWhenTakenBy();
        for (QuestManager.DailyEntry e : all) {
            if (accepted.contains(e.questId()) || e.taken() >= hideFrom) {
                hidden++; // da co nguoi nhan/dang lam/xong -> an khoi danh sach
                continue;
            }
            if (filter == 0 || e.template().difficulty().ordinal() == filter - 1) {
                shown.add(e);
            }
        }

        SimpleContainer inv = new SimpleContainer(54);
        Map<Integer, String> actions = new HashMap<>();

        inv.setItem(SLOT_ALL, button(Items.BOOK, "§eTất cả nhiệm vụ",
                "§7Tổng: §f" + all.size() + " nhiệm vụ hôm nay"));
        inv.setItem(SLOT_EASY, button(Items.GREEN_DYE, "§aDễ", "§7Lọc nhiệm vụ dễ"));
        inv.setItem(SLOT_NORMAL, button(Items.YELLOW_DYE, "§eTrung bình", "§7Lọc nhiệm vụ trung bình"));
        inv.setItem(SLOT_HARD, button(Items.RED_DYE, "§cKhó", "§7Lọc nhiệm vụ khó"));
        inv.setItem(SLOT_ACTIVE, button(Items.EXPERIENCE_BOTTLE, "§bNhiệm vụ đang làm",
                "§7Xem tiến độ và thời hạn",
                "§8Đã nhận: §f" + hidden + " nhiệm vụ hôm nay"));
        inv.setItem(SLOT_CLOSE, button(Items.BARRIER, "§cĐóng", "§7Đóng giao diện"));

        int perPage = LAST_QUEST_SLOT - FIRST_QUEST_SLOT + 1;
        int pages = Math.max(1, (shown.size() + perPage - 1) / perPage);
        int p = Math.min(Math.max(1, page), pages);
        int from = (p - 1) * perPage;

        int slot = FIRST_QUEST_SLOT;
        for (int i = from; i < shown.size() && slot <= LAST_QUEST_SLOT; i++) {
            QuestManager.DailyEntry entry = shown.get(i);
            inv.setItem(slot, questItem(entry));
            actions.put(slot, entry.questId());
            slot++;
        }
        if (pages > 1) {
            inv.setItem(45, button(Items.ARROW, "\u00a7e\u00ab Trang truoc",
                    "\u00a77Trang " + Math.max(1, p - 1) + "/" + pages));
            inv.setItem(53, button(Items.ARROW, "\u00a7eTrang sau \u00bb",
                    "\u00a77Trang " + Math.min(pages, p + 1) + "/" + pages));
            inv.setItem(49, button(Items.PAPER, "\u00a76Trang \u00a7e" + p + "\u00a77/\u00a7e" + pages,
                    "\u00a77Dang hien \u00a7f" + (from + 1) + "\u00a77-\u00a7f"
                            + Math.min(shown.size(), from + perPage) + "\u00a77/\u00a7e" + shown.size()));
            actions.put(45, "__prev");
            actions.put(53, "__next");
        }

        open(player, inv, actions, filter, "§6§lNhiệm vụ RankQuest");
    }

    public static void openActive(ServerPlayer player) {
        String name = player.getName().getString();
        List<QuestManager.PlayerQuest> all = quests().todayQuests(name);
        // tach 2 nhom: dang lam (ACTIVE) va da lam (DONE/EXPIRED/CLEARED)
        List<QuestManager.PlayerQuest> active = new ArrayList<>();
        List<QuestManager.PlayerQuest> finished = new ArrayList<>();
        for (QuestManager.PlayerQuest q : all) {
            if ("ACTIVE".equals(q.status())) {
                active.add(q);
            } else if (!"CLEARED".equals(q.status())) {
                finished.add(q);
            }
        }

        SimpleContainer inv = new SimpleContainer(54);
        Map<Integer, String> actions = new HashMap<>();

        inv.setItem(0, button(Items.BOOK, "§eQuay lại danh sách", "§7Về danh sách nhiệm vụ"));
        inv.setItem(8, button(Items.BARRIER, "§cĐóng", "§7Đóng giao diện"));

        int cancelled = quests().cancelledToday(name);
        int cancelLimit = quests().templates().settings().cancelPerDay();
        inv.setItem(4, button(Items.RED_STAINED_GLASS_PANE, "§cHuỷ nhiệm vụ",
                "§7Đã huỷ hôm nay: §e" + cancelled + "§7/§e" + cancelLimit,
                "§8Click vào nhiệm vụ vàng bên dưới để huỷ"));

        inv.setItem(2, button(Items.EXPERIENCE_BOTTLE, "§bĐang làm: §e" + active.size(),
                "§7Số nhiệm vụ bạn đang làm"));

        if (finished.isEmpty()) {
            inv.setItem(6, button(Items.LIME_DYE, "§aĐã làm: §e0",
                    "§7Chưa có nhiệm vụ nào xong hôm nay"));
        } else {
            inv.setItem(6, button(Items.LIME_DYE, "§aĐã làm: §e" + finished.size(),
                    "§7Danh sách nhiệm vụ đã xong / quá hạn",
                    "§8Click để dọn khỏi GUI (giữ lịch sử)"));
            actions.put(6, "__clear");
        }

        int slot = 9;
        if (!active.isEmpty()) {
            inv.setItem(slot++, item(Items.YELLOW_DYE, "§e§lĐANG LÀM §7(" + active.size() + ")"));
        }
        for (QuestManager.PlayerQuest q : active) {
            if (slot > LAST_QUEST_SLOT) {
                break;
            }
            inv.setItem(slot, item(Items.YELLOW_STAINED_GLASS_PANE,
                    "§eĐang làm §7- §f" + q.template().describe(),
                    "§7Độ khó: " + q.template().difficulty().color() + q.template().difficulty().label(),
                    "§7Tiến độ: §e" + q.progress() + "§7/§e" + q.required(),
                    "§7Thưởng: §e" + q.template().reward() + " Point",
                    "§7Hạn: §f" + timeLeft(q.deadlineAt()),
                    "§8Click để huỷ nhiệm vụ này"));
            actions.put(slot, q.questId());
            slot++;
        }

        if (!finished.isEmpty() && slot <= LAST_QUEST_SLOT) {
            inv.setItem(slot++, item(Items.LIME_DYE, "§a§lĐÃ LÀM §7(" + finished.size() + ")",
                    "§8Click ô §aĐã làm §8ở trên để dọn danh sách"));
        }
        for (QuestManager.PlayerQuest q : finished) {
            if (slot > LAST_QUEST_SLOT) {
                break;
            }
            boolean expired = "EXPIRED".equals(q.status());
            inv.setItem(slot, item(expired ? Items.RED_STAINED_GLASS_PANE : Items.LIME_STAINED_GLASS_PANE,
                    (expired ? "§cĐã quá hạn" : "§aĐã hoàn thành") + " §7- §f" + q.template().describe(),
                    "§7Độ khó: " + q.template().difficulty().color() + q.template().difficulty().label(),
                    "§7Tiến độ: §e" + q.progress() + "§7/§e" + q.required(),
                    "§7Thưởng: §e" + q.template().reward() + " Point",
                    expired ? "§8Nhiệm vụ đã hết hạn" : "§8Đã nhận thưởng"));
            slot++;
        }

        if (all.isEmpty()) {
            inv.setItem(22, button(Items.BARRIER, "§7Chưa có nhiệm vụ nào",
                    "§7Hãy nhận nhiệm vụ ở danh sách"));
        }

        open(player, inv, actions, -1, "§6§lNhiệm vụ đang làm");
    }

    private static void open(ServerPlayer player, SimpleContainer inv, Map<Integer, String> actions,
                             int filter, String title) {
        open(player, inv, actions, filter, 1, title);
    }

    private static void open(ServerPlayer player, SimpleContainer inv, Map<Integer, String> actions,
                             int filter, int page, String title) {
        player.openMenu(new SimpleMenuProvider(
                (syncId, playerInventory, p) -> new QuestMenu(syncId, playerInventory, inv, actions,
                        filter, page),
                Component.literal(title)));
    }

    // ---------------- items ----------------

    private static ItemStack questItem(QuestManager.DailyEntry entry) {
        QuestTemplate t = entry.template();
        int shown = Math.min(entry.slotsTotal(), quests().hideWhenTakenBy());
        String slots = "§7Slot: §e" + Math.max(0, shown - entry.taken()) + "§7/§e" + shown;
        Item icon = switch (t.type()) {
            case KILL -> Items.IRON_SWORD;
            case MINE -> Items.IRON_PICKAXE;
            case FARMING -> Items.WHEAT;
            case MOVE -> Items.LEATHER_BOOTS;
            case JUMP -> Items.SLIME_BALL;
        };
        return item(icon, t.difficulty().color() + t.describe(),
                "§7Loại: §f" + t.type().label(),
                "§7Độ khó: " + t.difficulty().color() + t.difficulty().label(),
                "§7Thưởng: §e" + t.reward() + " Point",
                slots,
                "§8Click để nhận nhiệm vụ");
    }

    private static ItemStack item(Item item, String name, String... lore) {
        ItemStack stack = new ItemStack(item);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        if (lore.length > 0) {
            List<Component> lines = new ArrayList<>();
            for (String line : lore) {
                lines.add(Component.literal(line));
            }
            stack.set(DataComponents.LORE, new ItemLore(lines));
        }
        return stack;
    }

    private static ItemStack button(Item item, String name, String... lore) {
        return item(item, name, lore);
    }

    private static String timeLeft(long deadlineAt) {
        long seconds = deadlineAt - System.currentTimeMillis() / 1000L;
        if (seconds <= 0) {
            return "đã hết hạn";
        }
        long hours = seconds / 3600;
        long minutes = (seconds % 3600) / 60;
        return hours > 0 ? hours + " giờ " + minutes + " phút" : minutes + " phút";
    }

    // ---------------- menu ----------------

    private static final class QuestMenu extends ChestMenu {

        private final Map<Integer, String> questIds;
        private final int filter;
        private final int page;

        QuestMenu(int syncId, net.minecraft.world.entity.player.Inventory playerInventory,
                  net.minecraft.world.Container container, Map<Integer, String> questIds,
                  int filter, int page) {
            super(MenuType.GENERIC_9x6, syncId, playerInventory, container, 6);
            this.questIds = questIds;
            this.filter = filter;
            this.page = page;
        }

        @Override
        public void clicked(int slotId, int button, ClickType clickType, net.minecraft.world.entity.player.Player player) {
            if (!(player instanceof ServerPlayer serverPlayer)) {
                return;
            }
            // Chan lay item: khong bao gio goi super -> khong item nao roi ra ngoai
            if (slotId == SLOT_CLOSE) {
                serverPlayer.closeContainer();
                return;
            }
            if (slotId == SLOT_ACTIVE) {
                reopen(serverPlayer, () -> openActive(serverPlayer));
                return;
            }
            if (slotId == SLOT_ALL) {
                reopen(serverPlayer, () -> openMain(serverPlayer, 0));
                return;
            }
            if (slotId == SLOT_EASY || slotId == SLOT_NORMAL || slotId == SLOT_HARD) {
                int target = slotId - SLOT_EASY + 1;
                reopen(serverPlayer, () -> openMain(serverPlayer, target));
                return;
            }
            String nav = questIds.get(slotId);
            if ("__prev".equals(nav)) {
                int target = Math.max(1, page - 1);
                reopen(serverPlayer, () -> openMain(serverPlayer, filter, target));
                return;
            }
            if ("__next".equals(nav)) {
                reopen(serverPlayer, () -> openMain(serverPlayer, filter, page + 1));
                return;
            }
            if (slotId == 0 && filter == -1) {
                reopen(serverPlayer, () -> openMain(serverPlayer, 0));
                return;
            }
            if (slotId == 4 && filter == -1) {
                return; // o hien thi so lan huy, khong lam gi
            }
            if (slotId == 2 && filter == -1) {
                return; // o hien thi so nhiem vu dang lam
            }
            if (slotId == 6 && filter == -1) {
                quests().clearDone(serverPlayer.getName().getString(), message -> {
                    serverPlayer.sendSystemMessage(Component.literal(message));
                    openActive(serverPlayer);
                });
                return;
            }

            String questId = questIds.get(slotId);
            if (questId == null) {
                return;
            }
            if (filter == -1) {
                boolean cancellable = quests().todayQuests(serverPlayer.getName().getString()).stream()
                        .anyMatch(q -> q.questId().equals(questId) && "ACTIVE".equals(q.status()));
                if (!cancellable) {
                    serverPlayer.sendSystemMessage(Component.literal("§7Chỉ huỷ được nhiệm vụ đang làm."));
                    return;
                }
                quests().cancel(serverPlayer.getName().getString(), questId, message -> {
                    serverPlayer.sendSystemMessage(Component.literal(message));
                    openActive(serverPlayer);
                });
                return;
            }
            quests().accept(serverPlayer.getName().getString(), questId, message -> {
                serverPlayer.sendSystemMessage(Component.literal(message));
                openMain(serverPlayer, Math.max(0, filter));
            });
        }

        @Override
        public ItemStack quickMoveStack(net.minecraft.world.entity.player.Player player, int index) {
            return ItemStack.EMPTY;
        }

        private void reopen(ServerPlayer player, Runnable action) {
            var server = com.rankquest.api.RankQuestAPI.server();
            if (server != null) {
                server.execute(action);
            } else {
                action.run();
            }
        }
    }
}
