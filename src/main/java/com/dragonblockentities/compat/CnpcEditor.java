package com.dragonblockentities.compat;

import com.dragonblockentities.entity.DbeMobEntity;
import com.dragonblockentities.client.AtlasCatalog;
import com.dragonblockentities.client.AtlasText;
import com.dragonblockentities.DbeText;
import kamkeel.npcs.network.PacketClient;
import kamkeel.npcs.network.packets.request.npc.ModelDataSavePacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.resources.I18n;
import noppes.npcs.client.gui.mainmenu.GuiNpcAI;
import noppes.npcs.client.gui.mainmenu.GuiNpcDisplay;
import noppes.npcs.client.gui.model.GuiCreationScreen;
import noppes.npcs.client.gui.util.GuiCustomScroll;
import noppes.npcs.client.gui.util.GuiNPCInterface;
import noppes.npcs.client.gui.util.GuiNpcButton;
import noppes.npcs.client.gui.util.GuiNpcLabel;
import noppes.npcs.client.gui.util.GuiNpcTextField;
import noppes.npcs.entity.EntityCustomNpc;

import java.util.ArrayList;
import java.util.List;

/** Controls owned and drawn by the existing NPC+ pages. No separate screen or draft NPC. */
final class CnpcEditor {
    private static final int COMBAT = 14760, FILTER = 14761, LOOKS = 14762, BACK = 14763, IDLE = 14764;

    static void update(GuiScreen screen, int mouseX, int mouseY) {
        if (screen instanceof GuiCreationScreen) {
            models((GuiCreationScreen)screen, mouseX, mouseY);
        } else if (screen instanceof GuiNpcAI || screen instanceof GuiNpcDisplay) {
            GuiNPCInterface page = (GuiNPCInterface)screen;
            if (!(page.npc instanceof EntityCustomNpc)) return;
            EntityCustomNpc npc = (EntityCustomNpc)page.npc;
            boolean display = page instanceof GuiNpcDisplay;
            int x = page.guiLeft + (display ? 259 : 300), width = display ? 156 : 110;
            toggle(page, npc, COMBAT, x, page.guiTop + (display ? 50 : 10), width);
            toggle(page, npc, IDLE, x, page.guiTop + (display ? 27 : 35), width);
        }
    }

    private static void toggle(final GuiNPCInterface page, final EntityCustomNpc npc, int id, int x, int y, int width) {
        final boolean idle = id == IDLE;
        GuiNpcButton button = page.getButton(id);
        if (button == null) {
            button = new GuiNpcButton(id, x, y, width, 20, "") {
                @Override public boolean mousePressed(Minecraft mc, int mx, int my) {
                    if (page.hasSubGui() || !super.mousePressed(mc, mx, my) || !CnpcModels.nativeModel(npc))
                        return false;
                    if (idle) CnpcModels.setIdle(npc, !CnpcModels.idleEnabled(npc));
                    else CnpcModels.setCombat(npc, !CnpcModels.enabled(npc));
                    // The model editor saves on close. Display and AI only save their own tabs.
                    if (!(page instanceof GuiCreationScreen))
                        PacketClient.sendClient(new ModelDataSavePacket(npc.modelData.writeToNBT()));
                    return false;
                }
            };
            page.addButton(button);
        }
        button.enabled = CnpcModels.nativeModel(npc);
        if (idle) button.setDisplayText(CnpcModels.idleEnabled(npc) ? "dbe.npc.idle.on" : "dbe.npc.idle.off");
        else button.setDisplayText(CnpcModels.enabled(npc) ? "dbe.npc.on" : "dbe.npc.off");
        button.setHoverText(!button.enabled ? "dbe.npc.pick" : idle ? "dbe.npc.idle.tip" : "");
    }

    private static void alignPreview(GuiCreationScreen page) {
        if (!CnpcModels.nativeModel(page.npc)) return;
        GuiNpcButton title = page.getButton(1);
        if (title == null) return;
        int center = title.xPosition + title.width / 2;
        // NPC+ shifts external models 50 units right. Drawing and drag/scroll
        // detection share the same anchor, but the buttons were already built.
        page.xOffset = center - (page.guiLeft + 190);
        GuiNpcButton minus = page.getButton(666), plus = page.getButton(667);
        GuiNpcButton left = page.getButton(668), right = page.getButton(669);
        if (minus == null || plus == null || left == null || right == null) return;
        int dx = center - (minus.xPosition + plus.xPosition + plus.width) / 2;
        minus.xPosition += dx;
        left.xPosition += dx;
        right.xPosition += dx;
        plus.xPosition += dx;
    }

    private static String fit(String caption, int width) {
        net.minecraft.client.gui.FontRenderer font = Minecraft.getMinecraft().fontRenderer;
        if (font.getStringWidth(caption) <= width) return caption;
        String compact = AtlasText.compact(caption);
        return font.getStringWidth(compact) <= width ? compact
                : font.trimStringToWidth(compact, Math.max(0,width-10)) + "…";
    }

    // Shared SelectedFighter classes collapse hundreds of DBE keys in NPC+'s class list.
    // Use the visible DBE rows instead. Leave the original middle button and non-DBE models alone.
    private static void arrow(final GuiCreationScreen page, final Roster rows, final int step) {
        GuiNpcButton original=page.getButton(step<0?0:2);
        if(original==null) return;
        original.visible=original.enabled=false;
        GuiNpcButton arrow=new GuiNpcButton(step<0?14765:14766, original.xPosition, original.yPosition,
                original.width, original.height, step<0?"<":">") {
            @Override public boolean mousePressed(Minecraft mc,int mx,int my) {
                if(!page.hasSubGui() && super.mousePressed(mc,mx,my)) rows.step(step);
                return false;
            }
        };
        page.addButton(arrow);
    }

    private static void models(GuiCreationScreen page, int mouseX, int mouseY) {
        if (page.hasSubGui()) return;
        DbeMobEntity mob = CnpcModels.model(page.npc);
        String current = mob == null ? null : mob.getProfile().registryName;
        if (mob != null && mob.getClass().isMemberClass()) CnpcModels.select(page.npc, current);

        Roster rows = (Roster)page.getScroll(LOOKS);
        String query = rows == null ? "" : page.getTextField(FILTER).getText();
        int offset = -1;
        String folder = rows == null ? null : rows.folder;
        int parentOffset = rows == null ? 0 : rows.parentOffset;
        // Rebuild only after NPC+ has finished dispatching the mouse click.
        if (rows != null && !query.equals(rows.query)) {
            folder = null;
            rows.pending = null;
            rows.goBack = false;
        } else if (rows != null && rows.goBack) {
            rows.goBack = false;
            rows.pending = null;
            folder = null;
            offset = parentOffset;
        } else if (rows != null && rows.pending != null) {
            AtlasCatalog.Row choice = rows.pending;
            rows.pending = null;
            if (choice.folder() && rows.expand) {
                parentOffset = rows.scrollY;
                folder = choice.name;
            } else if (!choice.initialKey().equals(current) && CnpcModels.select(page.npc, choice.initialKey())) {
                current = choice.initialKey();
                page.npc.textureLocation = null;
                offset = rows.revealChoice ? -1 : rows.scrollY;
                page.initGui();
                rows = null;
            }
        }
        if (rows == null) {
            // NPC+ rebuilds the preview controls on resize and model changes.
            alignPreview(page);
            int width = Math.min(146, Math.max(100, page.width - page.guiLeft - 308));
            int x = Math.min(page.guiLeft + 342, page.width - width - 4);
            int y = page.guiTop + (x < page.guiLeft + 264 ? 24 : 0);
            // The regular human model also has Save / Load and NPCDBC's DBC Model button.
            for (int id : new int[]{44, 45, 500}) {
                GuiNpcButton existing = page.getButton(id);
                if (existing != null && existing.visible) y = Math.max(y, existing.yPosition + 24);
            }
            page.addLabel(new GuiNpcLabel(LOOKS, "dbe.npc.find", x, y + 3, 0xffffff));
            page.addButton(new GuiNpcButton(BACK, x, y - 1, width, 16, "") {
                @Override public boolean mousePressed(Minecraft mc, int mx, int my) {
                    if (!page.hasSubGui() && super.mousePressed(mc, mx, my))
                        ((Roster)page.getScroll(LOOKS)).goBack = true;
                    return false;
                }
            });
            GuiNpcTextField field = new GuiNpcTextField(FILTER, page, Minecraft.getMinecraft().fontRenderer,
                x, y + 16, width, 18, query);
            page.addTextField(field);
            rows = new Roster();
            rows.guiLeft = x;
            rows.guiTop = y + 37;
            int bottom = x >= page.guiLeft + 286 ? 174 : 197;
            rows.setSize(width, page.guiTop + bottom - rows.guiTop);
            page.addScroll(rows);
            if(current!=null) {
                arrow(page,rows,-1);
                arrow(page,rows,1);
            }
        }
        if (!query.equals(rows.query) || !java.util.Objects.equals(folder, rows.folder) || rows.revision != AtlasText.revision()) {
            rows.parentOffset = parentOffset;
            rows.filter(query, folder, current, offset);
            for(int id=14765;id<=14766;id++) {
                GuiNpcButton step=page.getButton(id);
                if(step!=null) step.enabled=rows.entries.size()>1 || rows.entries.size()==1 && rows.selected<0;
            }
            GuiNpcButton title = page.getButton(1);
            String caption = AtlasCatalog.editorTitle(current);
            if (title != null && caption != null) {
                int room = title.width - 8;
                net.minecraft.client.gui.FontRenderer font = Minecraft.getMinecraft().fontRenderer;
                String shortCaption = caption;
                if (font.getStringWidth(caption) > room && font.getStringWidth(AtlasText.compact(caption)) > room)
                    shortCaption = AtlasCatalog.modelTitleWithoutOutfit(current).replace("（"," - ").replace("）","");
                title.setDisplayText(fit(shortCaption,room));
                title.setHoverText(caption + "\n" + current);
            }
            String count = " (" + rows.entries.size() + ")";
            page.getLabel(LOOKS).label = I18n.format("dbe.npc.find") + count;
            page.getLabel(LOOKS).enabled = folder == null;
            page.getButton(BACK).visible = folder != null;
            if (folder != null) {
                GuiNpcButton back=page.getButton(BACK);
                back.setDisplayText("<  " + fit(DbeText.text(folder),back.width-Minecraft.getMinecraft().fontRenderer.getStringWidth("<  "+count)-6) + count);
            }
        }
        if (rows.guiLeft >= page.guiLeft + 286) {
            toggle(page, page.npc, IDLE, rows.guiLeft, page.guiTop + 177, rows.xSize);
            toggle(page, page.npc, COMBAT, rows.guiLeft, page.guiTop + 200, rows.xSize);
        }
        // NPC+ consumes the wheel before drawing its scrolls. Let the list handle it
        // when the two hit areas overlap, without moving the preview or its controls.
        if (page.allowRotate && rows.isMouseOver(mouseX, mouseY)) {
            rows.restoreRotate = true;
            page.allowRotate = false;
        }
    }

    static void afterDraw(GuiScreen screen) {
        if (!(screen instanceof GuiCreationScreen)) return;
        GuiCreationScreen page = (GuiCreationScreen)screen;
        Roster rows = (Roster)page.getScroll(LOOKS);
        if (rows != null && rows.restoreRotate) {
            page.allowRotate = true;
            rows.restoreRotate = false;
        }
    }

    private static final class Roster extends GuiCustomScroll {
        private List<AtlasCatalog.Row> entries = new ArrayList<>();
        private AtlasCatalog.Row pending;
        private String query, folder;
        private int revision;
        private int parentOffset;
        private boolean restoreRotate, goBack, expand, revealChoice;

        void step(int delta) {
            int size=entries.size();
            if(size==0) return;
            int at=pending==null?selected:entries.indexOf(pending);
            pending=entries.get(at<0?(delta>0?0:size-1):Math.floorMod(at+delta,size));
            expand=false;
            revealChoice=true;
        }

        Roster() {
            // GuiCreationScreen's listener is for Pixelmon and writes extra.Name.
            super(null, LOOKS, 1);
        }

        void filter(String text, String group, String current, int offset) {
            boolean reveal = query == null || group != null;
            revision = AtlasText.revision();
            query = text;
            folder = group;
            entries = AtlasCatalog.browse(text, folder);
            List<String> names = new ArrayList<>();
            selected = -1;
            for (AtlasCatalog.Row row : entries) {
                if (row.contains(current)) selected = names.size();
                names.add(row.caption(folder != null));
            }
            setUnsortedList(names);
            hover = -1;
            int pos = offset >= 0 ? offset : reveal ? (selected - 2) * 14 : 0;
            scrollY = Math.max(0, Math.min(pos, maxScrollY));
        }

        @Override public void mouseClicked(int x, int y, int button) {
            if (button != 0 || !isMouseOver(x, y) || x >= guiLeft + xSize - 10 || hover < 0 || hover >= entries.size()) return;
            // A first click always applies a model. Click the same character again for its versions.
            expand=selected==hover;
            revealChoice=false;
            super.mouseClicked(x, y, button);
            if (selected >= 0 && selected < entries.size()) pending = entries.get(selected);
        }
    }
}
