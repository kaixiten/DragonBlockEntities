package com.dragonblockentities.client;

import JinRyuu.JRMCore.JRMCoreGuiButtons02;
import JinRyuu.JRMCore.JRMCoreGuiButtons03;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import java.lang.ref.WeakReference;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.util.StatCollector;
import net.minecraftforge.client.event.GuiScreenEvent;

/** One more slot on the DBC V navbar, including the optional stat sheet replacement. */
public final class DbcRosterButton {
    private WeakReference<List<GuiButton>> controls;
    private GuiButton entry;

    @SubscribeEvent
    @SuppressWarnings("unchecked")
    public void init(GuiScreenEvent.InitGuiEvent.Post event) {
        String name=event.gui.getClass().getName();
        controls=null;
        entry=null;
        if(!name.startsWith("JinRyuu.") && !name.startsWith("kamkeel.npcdbc.client.gui.dbc."))return;
        controls=new WeakReference<List<GuiButton>>(event.buttonList);
        entry=new JRMCoreGuiButtons02(0x444245,0,0,StatCollector.translateToLocal("dbe.nav.atlas"),0,8046079);
    }

    @SubscribeEvent
    public void draw(GuiScreenEvent.DrawScreenEvent.Post event) {
        if(controls==null)return;
        Minecraft mc=Minecraft.getMinecraft();
        List<GuiButton> buttons=controls.get();
        if(buttons==null || event.gui!=mc.currentScreen || mc.thePlayer==null)return;
        // JRMCore rebuilds the list every draw. NPC+DBC keeps it until initGui.
        // The horizontal icon row is distinct from the help buttons down the left.
        int right=-1,top=-1;
        for(GuiButton button:buttons) {
            if(button instanceof JRMCoreGuiButtons03 && button.visible && button.xPosition>right) {
                right=button.xPosition;
                top=button.yPosition;
            }
        }
        if(right<0 || top<event.gui.height/2)return;
        for(GuiButton button:buttons) {
            if(button!=entry && button.visible && button.yPosition==top)
                right=Math.max(right,button.xPosition+button.width-20);
        }
        int left=right+21;
        if(left+20>event.gui.width || top+20>event.gui.height)return;
        entry.xPosition=left;
        entry.yPosition=top;
        if(!buttons.contains(entry)){
            buttons.add(entry);
            entry.drawButton(mc,event.mouseX,event.mouseY);
        }
        if(event.mouseX>=left && event.mouseX<left+20 && event.mouseY>=top && event.mouseY<top+20){
            String tip=StatCollector.translateToLocal("dbe.nav.hint");
            int width=mc.fontRenderer.getStringWidth(tip);
            int x=Math.min(left,event.gui.width-width-6);
            Gui.drawRect(x-4,top-17,x+width+4,top-2,0xf0101010);
            mc.fontRenderer.drawStringWithShadow(tip,x,top-14,0xffffff);
        }
    }

    @SubscribeEvent
    public void click(GuiScreenEvent.ActionPerformedEvent.Pre event) {
        if(entry==null || event.button!=entry)return;
        event.setCanceled(true);
        Minecraft mc=Minecraft.getMinecraft();
        entry.func_146113_a(mc.getSoundHandler());
        mc.displayGuiScreen(GuiScreen.isShiftKeyDown()?new GuiParty(event.gui):new GuiFighterAtlas(event.gui));
    }
}
