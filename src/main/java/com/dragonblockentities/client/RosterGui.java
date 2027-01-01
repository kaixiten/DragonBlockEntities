package com.dragonblockentities.client;

import static com.dragonblockentities.DbeText.tr;

import cpw.mods.fml.common.Loader;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;

/** Shared frame and controls. Never change JRMCore's global menu textures. */
abstract class RosterGui extends GuiScreen {
    static final int THEME=90;
    private enum Theme {
        DARK("dbe.ui.dark","dark"), LIGHT("dbe.ui.light","light"), BLUE("dbe.ui.blue",null);
        final String title;
        final ResourceLocation panel,controls;
        Theme(String title,String suffix) {
            this.title=title;
            panel=new ResourceLocation(suffix==null?"jinryuumodscore:gui.png":"npcdbc:textures/gui/gui_"+suffix+".png");
            controls=new ResourceLocation(suffix==null?"jinryuumodscore:button1.png":"npcdbc:textures/gui/button_"+suffix+".png");
        }
        Theme next(){return this==DARK?LIGHT:this==LIGHT?BLUE:DARK;}
    }

    private static Theme choice;
    private Theme theme;
    private int textRevision;
    final boolean languageChanged() {
        if(textRevision==AtlasText.revision())return false;
        textRevision=AtlasText.revision();
        return true;
    }
    private boolean textured;
    int x,y,w,h,r,b,ink,emphasis;
    boolean mono,dark;

    private File preference(){return new File(mc.mcDataDir,"config/dbe-roster-theme.txt");}

    private Theme current(){
        // An old preference may have been written while the addon was installed.
        if(!canSwitchTheme())return Theme.BLUE;
        if(choice!=null)return choice;
        File f=preference();
        if(f.isFile())try {
            String name=new String(Files.readAllBytes(f.toPath()),StandardCharsets.UTF_8).trim();
            for(Theme t:Theme.values())if(t.name().equalsIgnoreCase(name))return choice=t;
        }catch(IOException ignored){}
        // The addon can be absent. Its own screen may never have been opened.
        try {
            Class<?> cfg=Class.forName("kamkeel.npcdbc.config.ConfigDBCClient");
            if(!cfg.getField("DarkMode").getBoolean(null))return Theme.LIGHT;
        }catch(ReflectiveOperationException | LinkageError ignored){}
        return Theme.DARK;
    }

    @Override public void initGui(){
        w=Math.min(396,width-12); h=Math.min(224,height-28);
        x=(width-w)/2; y=(height-h+18)/2; r=x+w; b=y+h;
        apply(current());
        textRevision=AtlasText.revision();
    }

    private boolean available(ResourceLocation texture){
        try(java.io.InputStream input=mc.getResourceManager().getResource(texture).getInputStream()){
            return input!=null;
        }catch(IOException missing){return false;}
    }

    private void apply(Theme next){
        theme=next;
        mono=theme!=Theme.BLUE;
        dark=theme==Theme.DARK;
        textured=!mono || available(theme.panel) && available(theme.controls);
        ink=color(0x101820,0xdadada,0x2b2b2b);
        emphasis=color(0x122a83,0xffffff,0x101010);
    }

    final int color(int blue,int onDark,int onLight){return !mono?blue:dark?onDark:onLight;}

    final boolean canSwitchTheme(){return Loader.isModLoaded("npcdbc");}
    final String themeTip(){
        return tr("dbe.ui.theme")+"  "+tr(theme.title)+"\n§7"+tr("dbe.ui.theme_tip",tr(theme.next().title));
    }
    final boolean cycleTheme(){
        if(!canSwitchTheme())return false;
        choice=theme.next();
        apply(choice);
        File f=preference();
        try {
            Files.createDirectories(f.getParentFile().toPath());
            Files.write(f.toPath(),Collections.singletonList(choice.name()),StandardCharsets.UTF_8);
            return true;
        }catch(IOException ex){return false;}
    }

    // Fallback for addon releases that lack the panel or controls texture.
    private void bevel(int l,int t,int width,int height,boolean hover) {
        int right=l+width,bottom=t+height;
        drawRect(l,t,right,bottom,dark?0xff090909:0xff515151);
        drawRect(l+1,t+1,right-1,bottom-1,dark?0xff555555:0xfff3f3f3);
        drawRect(l+2,t+2,right-1,bottom-1,dark?0xff1f1f1f:0xff909090);
        drawRect(l+2,t+2,right-2,bottom-2,dark?(hover?0xff555555:0xff353535):(hover?0xffe7e7e7:0xffc6c6c6));
    }

    final void drawWindow(){
        if(!textured){bevel(x,y,w,h,false);return;}
        mc.getTextureManager().bindTexture(theme.panel);
        GL11.glColor4f(1,1,1,1);
        for(int i=0;i<3;i++)for(int j=0;j<3;j++)
            func_152125_a(x+(i==0?0:i==1?12:w-12),y+(j==0?0:j==1?12:h-12),
                i==0?0:i==1?12:244,j==0?0:j==1?12:147,i==1?232:12,j==1?135:12,i==1?w-24:12,j==1?h-24:12,256,256);
    }

    private enum Kind { BUTTON, TAB, ACTIVE, SYMBOL, THEME }

    @SuppressWarnings("unchecked")
    final void navigation(int active){
        boolean party=active==70;
        buttonList.clear();
        for(int i=0;i<GuiFighterAtlas.TABS.length;i++)
            tab((party?31:1)+i,active,x+9+i*59,58,tr(GuiFighterAtlas.TABS[i]));
        tab(70,active,x+186,55,tr("dbe.ui.party"));
        if(canSwitchTheme())buttonList.add(new Control(THEME,r-41,y+8,15,"",Kind.THEME,0xffffff));
        arrow(party?14:4,r-23,y+8,"x");
    }
    @SuppressWarnings("unchecked")
    private void tab(int id,int active,int l,int width,String label){
        buttonList.add(new Control(id,l,y-18,width,label,active==id?Kind.ACTIVE:Kind.TAB,0xffffff));
    }
    @SuppressWarnings("unchecked")
    final void arrow(int id,int l,int t,String symbol){
        buttonList.add(new Control(id,l,t,15,symbol,Kind.SYMBOL,0xffffff));
    }
    @SuppressWarnings("unchecked")
    final GuiButton button(int id,int l,int t,int width,String label,int tint){
        GuiButton button=new Control(id,l,t,width&~1,label,Kind.BUTTON,tint);
        buttonList.add(button);
        return button;
    }

    // Keep the text on an integral screen-pixel grid at larger GUI scales.
    // Short button labels, including translations supplied by resource packs,
    // use the native font first and shrink by one scale step only when needed.
    final void fitLabel(String text,int space,int anchor,int top,boolean centered,int color,boolean shadow) {
        int pixels=fontRendererObj.getStringWidth(text);
        if(pixels>space) {
            int scale=Math.round((float)mc.displayWidth/Math.max(1,width));
            float factor=(scale-1f)/scale;
            if(scale>=3 && pixels*factor<=space) {
                GL11.glPushMatrix();
                try {
                    float left=anchor-(centered?.5F:1F)*pixels*factor;
                    GL11.glTranslatef(Math.round(left*scale)/(float)scale,top+4*(1-factor),0);
                    GL11.glScalef(factor,factor,1);
                    fontRendererObj.drawString(text,0,0,color,shadow);
                } finally {
                    GL11.glPopMatrix();
                }
                return;
            }
            text=AtlasText.compact(text);
            if(fontRendererObj.getStringWidth(text)>space)
                text=fontRendererObj.trimStringToWidth(text,Math.max(0,space-10))+"…";
            pixels=fontRendererObj.getStringWidth(text);
        }
        fontRendererObj.drawString(text,anchor-pixels/(centered?2:1),top,color,shadow);
    }

    private final class Control extends GuiButton {
        private final Kind kind;
        private final int tint;
        Control(int id,int l,int t,int width,String title,Kind kind,int tint){
            super(id,l,t,width,kind==Kind.SYMBOL || kind==Kind.THEME?15:20,title);
            this.kind=kind;
            this.tint=tint;
        }

        @Override public void drawButton(Minecraft client,int mx,int my){
            if(!visible)return;
            int l=xPosition,t=yPosition;
            boolean over=enabled && mx>=l && mx<l+width && my>=t && my<t+height;
            boolean tab=kind==Kind.TAB || kind==Kind.ACTIVE;
            boolean selected=kind==Kind.ACTIVE;
            if(kind==Kind.THEME){
                drawRect(l,t,l+15,t+15,over?0xffffffff:0xff1c1c1c);
                drawRect(l+1,t+1,l+14,t+14,0xff969696);
                drawRect(l+2,t+2,l+13,t+13,0xff252525);
                for(int i=0;i<11;i++)drawRect(l+2,t+2+i,l+13-i,t+3+i,0xfff4f4f4);
                return;
            }
            if(textured){
                client.getTextureManager().bindTexture(theme.controls);
                GL11.glColor4f(1,1,1,1);
                if(kind==Kind.SYMBOL){
                    int u="<".equals(displayString)?0:">".equals(displayString)?15:120;
                    drawTexturedModalRect(l,t,u,over?30:15,15,15);
                    return;
                }
                int v=tab?196+(selected?20:0)+(over?20:0):over?86:66;
                if(!mono && !tab)GL11.glColor3ub((byte)(tint>>16),(byte)(tint>>8),(byte)tint);
                int half=width/2;
                drawTexturedModalRect(l,t,0,v,half,height);
                drawTexturedModalRect(l+half,t,200-width+half,v,width-half,height);
                GL11.glColor4f(1,1,1,1);
            }else {
                bevel(l,t,width,height,over);
                if(kind==Kind.SYMBOL){
                    int ink=0xff000000|emphasis;
                    for(int i=-4;i<=4;i++){
                        int dx="<".equals(displayString)?Math.abs(i)-2:2-Math.abs(i);
                        if("x".equals(displayString)){
                            drawRect(l+6+i,t+7+i,l+9+i,t+8+i,ink);
                            dx=-i;
                        }
                        drawRect(l+6+dx,t+7+i,l+9+dx,t+8+i,ink);
                    }
                    return;
                }
            }
            int textColor=mono?emphasis:tab?(selected?0x11118c:0xf8f8f8):0x101010;
            if(mono && tab && !selected && !over)textColor=dark?0xc1c1c1:0x373737;
            if(mono && selected)drawRect(l+4,t+height-3,l+width-4,t+height-2,0xff000000|emphasis);
            if(mono && over && !tab)drawRect(l+2,t+height-3,l+width-2,t+height-2,0xff000000|emphasis);
            if(!mono && tab && !selected && over)textColor=0xffffa0;
            if(!enabled) {
                drawRect(l+2,t+2,l+width-2,t+height-2,0x44000000);
                textColor=mono && dark?0x939393:0x505050;
            }
            fitLabel(displayString,width-4,l+width/2,t+(height-8)/2,true,textColor,!mono && tab && !selected);
        }
    }
}
