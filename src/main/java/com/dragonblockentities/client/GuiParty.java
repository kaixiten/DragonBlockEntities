package com.dragonblockentities.client;

import com.dragonblockentities.client.atlas.FighterPreview;
import static com.dragonblockentities.DbeText.text;
import static com.dragonblockentities.DbeText.tr;
import com.dragonblockentities.entity.DbeMobEntity;
import com.dragonblockentities.entity.PartyChannel;
import com.dragonblockentities.roster.LookCatalog;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.nbt.NBTTagCompound;
import org.lwjgl.input.Keyboard;
import org.lwjgl.opengl.GL11;

public final class GuiParty extends RosterGui {
    public static final class Open extends CommandBase {
        private boolean requested;
        public String getCommandName(){return "dbeparty";}
        public String getCommandUsage(ICommandSender s){return "/dbeparty";}
        public boolean canCommandSenderUseCommand(ICommandSender s){return true;}
        public void processCommand(ICommandSender s,String[] args){
            requested=true;
        }
        @cpw.mods.fml.common.eventhandler.SubscribeEvent
        public void tick(cpw.mods.fml.common.gameevent.TickEvent.ClientTickEvent e) {
            if(!requested || e.phase!=cpw.mods.fml.common.gameevent.TickEvent.Phase.END) return;
            requested=false;
            Minecraft mc=Minecraft.getMinecraft();
            if(mc.theWorld!=null && mc.thePlayer!=null) mc.displayGuiScreen(new GuiParty(null));
        }
    }
    private final GuiScreen parent;
    private final FighterPreview renderer=new FighterPreview();
    private final DbeMobEntity[] models=new DbeMobEntity[5];
    private final String[] keys=new String[5];
    private NBTTagCompound data=new NBTTagCompound();
    private int leftEnd,rightStart,mid,row,selected=1;
    private int timer,confirmation,notice,dragX;
    private float angle;
    private String message="",expected="",tip;
    private boolean dragging,ready,opened;

    GuiParty(GuiScreen parent){this.parent=parent;}
    @Override public boolean doesGuiPauseGame(){return false;}
    @Override public void initGui(){
        super.initGui();
        leftEnd=x+10+w/3; rightStart=r-10-Math.max(94,w*29/100);
        mid=(leftEnd+rightStart)/2; row=(h-64)/4;
        dragging=false;
        if(!opened) {
            opened=true;
            // Returning from the atlas must wait for the current slot tokens.
            ready=false;
            data=new NBTTagCompound();
            syncModels();
            PartyChannel.openParty();
            PartyChannel.send(0,0,"");
        }
        rebuild();
    }
    @Override public void onGuiClosed() {
        opened=false;
        confirmation=notice=0;
        PartyChannel.closeParty();
        super.onGuiClosed();
    }
    private NBTTagCompound entry(int index){return data.getCompoundTag(""+index);}
    private int count(){
        int n=0;
        for(int i=1;i<=4;i++) if(data.hasKey(""+i)) n++;
        return n;
    }
    private String name(int index){
        LookCatalog.Look look=LookCatalog.get(entry(index).getString("key"));
        if (look==null) return entry(index).getString("key");
        return AtlasText.title(entry(index).getString("key"));
    }
    private String fit(String text,int width){
        if(fontRendererObj.getStringWidth(text)<=width)return text;
        return fontRendererObj.trimStringToWidth(text,Math.max(0,width-6))+"..";
    }
    private boolean hasActive(){
        for(int i=1;i<=4;i++) if(data.hasKey(""+i) && !entry(i).getBoolean("pending")) return true;
        return false;
    }
    private int ordersEnd(){return data.getInteger("summonSeconds")+data.getInteger("arrivalSeconds")>0?r-10-w/4:r-10;}
    private void rebuild(){
        navigation(70);
        int span=r-10-rightStart,half=(span-2)/2,top=b-84;
        NBTTagCompound d=entry(selected);
        boolean here=d.hasKey("max") && d.getInteger("dim")==mc.thePlayer.dimension;
        if(d.getBoolean("pending")) {
            button(PartyChannel.SUMMON,rightStart,top,span,data.getInteger("arrivalSlot")==selected?tr("dbe.party.eta",data.getInteger("arrivalSeconds")):tr("dbe.party.summon"),0xffdd58).enabled=
                    !d.hasKey("summonBlock") && data.getInteger("summonSeconds")==0 && data.getInteger("arrivalSlot")==0 && d.hasKey("previewHp");
            button(4,rightStart,top+23,span,confirmation>0?tr("dbe.party.confirm"):tr("dbe.party.dismiss"),confirmation>0?0xff8888:0xffd3bb);
        } else if(here) {
            boolean hold=d.getBoolean("hold"),down=d.getInteger("down")>0;
            button(hold?1:2,rightStart,top,half,hold?tr("dbe.party.follow"):tr("dbe.party.stay"),0xffffff);
            button(3,rightStart+half+2,top,half,tr("dbe.party.recall"),0xffffff).enabled=!data.hasKey("summonBlock");
            if(down || !d.getBoolean("berserk")) button(down?8:5,rightStart,top+23,half,down?tr("dbe.party.revive"):tr("dbe.party.talk"),down?0xffdd58:0xffffff);
            button(4,rightStart+half+2,top+23,half,confirmation>0?tr("dbe.party.confirm"):tr("dbe.party.dismiss"),confirmation>0?0xff8888:0xffd3bb);
        } else if(d.hasKey("id"))button(3,rightStart,top+23,span,tr("dbe.party.recall_one"),0xffffff).enabled=!data.hasKey("summonBlock");
        else if(ready)button(72,rightStart,top+23,span,tr("dbe.party.recruit"),0xffdd58).enabled=!data.getBoolean("disabled");
        if(d.hasKey("id") && !d.getBoolean("pending")) {
            int width=Math.min(92,rightStart-leftEnd-10);
            button(PartyChannel.WITHDRAW,mid-width/2,b-61,width,tr("dbe.party.withdraw"),0xffffff);
        }
        if(hasActive()) {
            int end=ordersEnd(), width=((end-x-14)/3)&~1;
            button(9,x+10,b-30,width,tr("dbe.party.follow_all"),0x9acbff);
            button(10,(x+10+end-width)/2,b-30,width,tr("dbe.party.stay_all"),0x9acbff);
            button(11,end-width,b-30,width,tr("dbe.party.recall_all"),0x9acbff).enabled=!data.hasKey("summonBlock");
        }
        if(PartyChannel.busy()) {
            for(Object obj:buttonList) {
                GuiButton button=(GuiButton)obj;
                int id=button.id;
                if(id>=1 && id<=11 || id==PartyChannel.SUMMON || id==PartyChannel.WITHDRAW) button.enabled=false;
            }
        }
    }
    private void syncModels(){
        for(int i=1;i<=4;i++){
            NBTTagCompound d=entry(i);
            String key=d.getString("key");
            if(!key.equals(keys[i])){
                keys[i]=key;
                models[i]=key.isEmpty()?null:FighterPreview.create(key,mc);
            }
            if(models[i]!=null) {
                float ratio=d.hasKey("max")?d.getFloat("hp")/Math.max(1,d.getFloat("max")):1;
                models[i].setHealth(Math.max(.01F,models[i].getMaxHealth()*ratio));
                // A new recruit can reuse a slot with the same model key.
                models[i].setOutfitWear(d.getByte("wear"));
            }
        }
    }
    @Override public void updateScreen(){
        if(languageChanged()){ notice=0; confirmation=0; rebuild(); }
        if(++timer%20==0) PartyChannel.send(0,0,"");
        for(DbeMobEntity m:models)if(m!=null)m.ticksExisted++;
        if(confirmation>0 && --confirmation==0) { notice=0;rebuild(); }
        if(notice>0) notice--;
        NBTTagCompound update=PartyChannel.poll();
        if(update==null) return;
        data=update;
        if(!ready && !entry(selected).hasKey("id"))
            for(int i=1;i<=4;i++)if(entry(i).hasKey("id")){selected=i;break;}
        ready=true;
        if(!expected.equals(entry(selected).getString("id"))) confirmation=0;
        if(!data.getString("message").isEmpty()) {
            message=AtlasText.partyMessage(data.getString("message"));
            notice=message.contains("\n")?95:40;
        }
        syncModels();
        rebuild();
    }
    @Override protected void actionPerformed(GuiButton control){
        int id=control.id;
        if(id==THEME){
            confirmation=notice=0;
            if(!cycleTheme()){message=tr("dbe.ui.theme_failed");notice=60;}
            rebuild();return;
        }
        if(id==14){ mc.displayGuiScreen(parent instanceof GuiFighterAtlas?((GuiFighterAtlas)parent).returnTo:parent); return; }
        if(id==70)return;
        if((id>=31 && id<=33) || id==72){
            GuiFighterAtlas atlas=parent instanceof GuiFighterAtlas?(GuiFighterAtlas)parent:new GuiFighterAtlas(parent);
            mc.displayGuiScreen(atlas);
            atlas.openFromParty(id<=33?id-30:id);
            return;
        }
        if(id==4 && confirmation==0){
            confirmation=80;expected=entry(selected).getString("id");
            notice=80;message=tr("dbe.party.dismiss_confirm");rebuild();return;
        }
        confirmation=notice=0;
        if(id>=9 && id<=11) PartyChannel.send(id-8,0,"");
        else if(id==PartyChannel.WITHDRAW || id==PartyChannel.SUMMON || id>=1 && id<=8) PartyChannel.send(id,selected,entry(selected).getString("id"));
        rebuild();
    }
    @Override protected void mouseClicked(int mx,int my,int button){
        if(button==0 && mx>=x+10 && mx<leftEnd && my>=y+24 && my<y+24+row*4){
            choose(1+(my-y-24)/row);return;
        }
        if(button==0 && mx>=leftEnd && mx<rightStart && my>=y+22 && my<(entry(selected).getBoolean("pending")?b-38:b-62)) {
            dragging=true;dragX=mx;return;
        }
        super.mouseClicked(mx,my,button);
    }
    @Override protected void mouseClickMove(int mx,int my,int button,long elapsed){
        if(dragging){angle+=(mx-dragX)*1.7F;dragX=mx;}
    }
    @Override protected void mouseMovedOrUp(int mx,int my,int button){dragging=false;}
    private void choose(int index){selected=index;confirmation=notice=0;angle=0;rebuild();}
    @Override protected void keyTyped(char c,int key){
        if(key==Keyboard.KEY_ESCAPE) mc.displayGuiScreen(parent);
        else if(key==Keyboard.KEY_UP || key==Keyboard.KEY_DOWN) choose(1+(selected+(key==Keyboard.KEY_UP?2:0))%4);
        else if(key>=Keyboard.KEY_1 && key<=Keyboard.KEY_4) choose(key-Keyboard.KEY_1+1);
        else super.keyTyped(c,key);
    }
    private void label(String text,int l,int t){fontRendererObj.drawString(text,l,t,ink);}
    private void right(String text,int end,int t,int color){
        fontRendererObj.drawString(text,end-fontRendererObj.getStringWidth(text),t,color);
    }
    private void center(String text,int cx,int top,int span,int color){
        fitLabel(text,span,cx,top,true,color,false);
    }
    private void bar(int l,int t,int span,int size,float ratio,int color){
        drawRect(l,t,l+span,t+size,color(0xff162732,0xff0c0c0c,0xff4b4b4b));
        drawRect(l+1,t+1,l+span-1,t+size-1,color(0xff39444e,0xff202020,0xffefefef));
        int amount=Math.round((span-2)*Math.max(0,Math.min(ratio,1)));
        if(amount>0){
            drawRect(l+1,t+1,l+1+amount,t+size-1,color(color,0xffe1e1e1,0xff333333));
            drawRect(l+1,t+1,l+1+amount,t+2,0x50ffffff);
        }
    }
    private void drawMembers(int mx,int my,float partial){
        label(fit(tr("dbe.party.members"),leftEnd-x-20-fontRendererObj.getStringWidth("4 / 4")),x+12,y+11);
        right(count()+" / 4",leftEnd-3,y+11,emphasis);
        for(int i=1;i<=4;i++){
            NBTTagCompound d=entry(i);
            int l=x+10,t=y+24+(i-1)*row,end=leftEnd;
            boolean focus=i==selected,over=mx>=l && mx<end && my>=t && my<t+row;
            boolean down=d.getInteger("down")>0;
            int edge=focus?color(0xffffd65a,0xffffffff,0xff0a0a0a):
                    over?color(0xffc6f1ff,0xffbcbcbc,0xff535353):color(0xff16334b,0xff161616,0xff999999);
            int fill=down?color(0xff53282e,0xff101010,0xff565656):focus?color(0xff1b395a,0xff505050,0xfff6f6f6):
                    over?color(0xff284864,0xff404040,0xffededed):color(0xff182938,0xff252525,0xffd8d8d8);
            drawRect(l,t,end,t+row-1,edge);
            drawRect(l+1,t+1,end-1,t+row-2,fill);
            int side=row-5;
            int portrait=down?color(0xff963d38,0xff363636,0xff949494):focus?color(0xff3273ac,0xff808080,0xffbababa):
                    color(0xff304c66,0xff555555,0xffb0b0b0);
            drawRect(l+2,t+2,l+2+side,t+2+side,portrait);
            if(!d.hasKey("id")){
                center("+",l+2+side/2,t+row/2-4,side,color(0xffe37f,0xffffff,0x151515));
                fontRendererObj.drawString(tr("dbe.party.empty"),l+side+9,t+row/2-4,color(0xa0b6cb,0xcacaca,0x484848));
                continue;
            }
            renderer.draw(this,models[i],0,null,
                l+2+side/2,t+2+side*2,side*5/2,l+2,t+2,l+2+side,t+2+side,partial,true);
            int info=l+side+7;
            AtlasCatalog base=AtlasCatalog.ALL.get(keys[i]);
            String title=base==null?name(i):text(base.name);
            String level=d.hasKey("xp")?tr("dbe.party.level",1+d.getInteger("xp")/100):"";
            int levelWidth=fontRendererObj.getStringWidth(level);
            int titleColor=color(focus?0xffdf58:0xffffff,0xffffff,down?0xffffff:0x111111);
            fontRendererObj.drawString(fit(title,end-info-levelWidth-8),info,t+5,titleColor,!mono);
            right(level,end-5,t+5,color(0xe8f3ff,0xeeeeee,down?0xffffff:0x282828));
            String state=data.getInteger("arrivalSlot")==i?tr("dbe.party.eta",data.getInteger("arrivalSeconds")):AtlasText.activity(d.getString("state"));
            if(down)state+="  "+tr("dbe.ui.seconds",(d.getInteger("down")+19)/20);
            int hue=color(down?0xffb8a5:d.getBoolean("hold")?0xffcf77:0xb0d9f7,0xdedede,down?0xf0f0f0:0x4a4a4a);
            fontRendererObj.drawString(fit(state,end-info-4),info,t+row/2-2,hue);
            float ratio=d.getFloat("hp")/Math.max(1,d.getFloat("max"));
            if(d.hasKey("max")) bar(info,t+row-10,end-info-5,5,ratio,ratio<.25F?0xffed5d45:0xff56d572);
            if(over) tip=name(i)+"\n§7"+tr("dbe.party.slot",i)+"  "+state;
        }
    }
    private String number(float value){
        if(!AtlasText.chinese()){
            if(value>=1_000_000_000)return shortNumber(value,1_000_000_000,"B");
            if(value>=1_000_000)return shortNumber(value,1_000_000,"M");
            if(value>=10_000)return shortNumber(value,1_000,"K");
            return Integer.toString((int)value);
        }
        if(value>=100000000)return (int)(value/100000000)+"亿";
        if(value>=100000)return (int)(value/10000)+"万";
        return Integer.toString((int)value);
    }
    private String shortNumber(float value,int unit,String suffix){
        int tenths=(int)(value*10d/unit);
        return (tenths/10)+(tenths%10==0?"":(AtlasText.spanish()?",":".")+tenths%10)+suffix;
    }
    private void stat(String name,String value,float ratio,int accent,int top){
        label(name,rightStart,top);
        fitLabel(value,r-15-rightStart-fontRendererObj.getStringWidth(name),r-11,top,false,emphasis,false);
        bar(rightStart,top+11,r-11-rightStart,6,ratio,accent);
    }
    private void drawMember(float partial){
        NBTTagCompound d=entry(selected);
        int span=r-10-rightStart;
        if(!d.hasKey("id")){
            center(ready?tr("dbe.party.empty"):tr("dbe.party.loading"),mid,y+82,rightStart-leftEnd-4,emphasis);
            if(ready)fontRendererObj.drawSplitString(tr("dbe.party.how_to"),rightStart,y+51,span,ink);
            return;
        }
        center(name(selected),mid,y+11,rightStart-leftEnd-6,emphasis);
        int rad=(rightStart-leftEnd)/4,feet=d.getBoolean("pending")?b-46:b-69;
        drawRect(mid-rad,feet-1,mid+rad,feet+2,0x43000000);
        drawRect(mid-rad+5,feet-2,mid+rad-5,feet+3,0x28000000);
        renderer.draw(this,models[selected],angle+8,null,mid,feet,feet-y-21,leftEnd+2,y+21,rightStart-2,feet+5,partial,false);
        if(d.getBoolean("pending")){
            label(tr("dbe.party.pending"),rightStart,y+11);
            if(!d.hasKey("previewHp")) {
                fontRendererObj.drawSplitString(tr("dbe.party.story_unavailable"),rightStart,y+35,span,ink);
                return;
            }
            label(tr("dbe.ui.hp"),rightStart,y+33);
            float max=d.getFloat("previewHp"),ratio=d.getFloat("ratio");
            right((ratio<1?number(Math.max(1F,ratio*max))+" / ":"")+number(max),r-11,y+33,emphasis);
            label(tr("dbe.ui.attack"),rightStart,y+48);
            right(number(d.getInteger("attack")),r-11,y+48,emphasis);
            label(tr("dbe.party.xp")+" "+d.getInteger("xp")%100,rightStart,y+63);
            right(tr("dbe.party.bond")+" "+d.getInteger("bond"),r-11,y+63,emphasis);
            center(d.hasKey("summonBlock")?tr(d.getString("summonBlock")):
                    tr("dbe.party.on_summon",tr("dbe.ui.minutes",d.getInteger("cooldownSeconds")/60)),
                    rightStart+span/2,y+79,span,emphasis);
            if(d.getBoolean("berserk")) {
                drawRect(rightStart,b-103,r-10,b-89,color(0xff782d29,0xff131313,0xff404040));
                center(tr("dbe.ui.danger"),rightStart+span/2,b-100,span-3,mono?0xffffff:0xffde93);
            }
            return;
        }
        if(!d.hasKey("max")){
            fontRendererObj.drawSplitString(tr("dbe.party.too_far"),rightStart,y+52,span,ink);
            return;
        }
        int xp=d.getInteger("xp"),bond=d.getInteger("bond");
        int step=(h-121)/4,top=y+27;
        label(tr("dbe.party.stats"),rightStart,y+11);
        float hp=d.getFloat("hp"),max=d.getFloat("max");
        stat(tr("dbe.ui.hp"),number(hp)+" / "+number(max),hp/Math.max(1,max),hp<max*.25F?0xffff664b:0xff49ce5e,top);
        stat(tr("dbe.party.xp"),xp>=900?tr("dbe.party.max"):xp%100+" / 100",xp>=900?1:xp%100/100F,0xffffbe33,top+step);
        stat(tr("dbe.party.bond"),bond+" / 100",bond/100F,0xffff7199,top+step*2);
        int t=top+step*3;
        label(tr("dbe.ui.attack"),rightStart,t);
        right(number(d.getInteger("attack")),r-11,t,emphasis);
        int down=d.getInteger("down"),rest=d.getInteger("rest");
        String state=down>0?tr("dbe.party.down_time",(down+19)/20):
            rest>0?tr("dbe.party.rest_time",(rest+19)/20):
            d.getInteger("dim")!=mc.thePlayer.dimension?tr("dbe.party.dimension",d.getInteger("dim")):
            d.getBoolean("berserk")?(d.getBoolean("hold")?tr("dbe.party.berserk_warning"):tr("dbe.ui.danger")):"";
        if(!state.isEmpty()){
            drawRect(rightStart,b-103,r-10,b-89,color(down>0?0xff782d29:0xff1a354f,0xff131313,0xff404040));
            center(state,rightStart+span/2,b-100,span-3,mono?0xffffff:0xffde93);
        } else {
            label(tr("dbe.party.order"),rightStart,b-100);
            right(text(d.getString("state")),r-10,b-100,emphasis);
        }
    }
    @Override public void drawScreen(int mx,int my,float partial){
        tip=null;
        drawDefaultBackground();
        drawWindow();
        drawMembers(mx,my,partial);
        drawMember(partial);
        boolean arriving=data.getInteger("arrivalSeconds")>0;
        int seconds=data.getInteger(arriving?"arrivalSeconds":"summonSeconds");
        if(count()>0 || seconds>0) {
            if(seconds>0) {
                int width=w/4, cx=r-10-width/2;
                center(tr(arriving?"dbe.party.travel":"dbe.party.timer"),cx,b-31,width-4,ink);
                center(String.format(java.util.Locale.ROOT,"%02d:%02d",seconds/60,seconds%60),cx,b-20,width-4,emphasis);
            }
            if(!hasActive()) center(tr(data.getBoolean("disabled")?"dbe.party.disabled":count()==0?"dbe.party.how_to":arriving?"dbe.party.en_route":seconds>0?"dbe.party.cooling":"dbe.party.pick"),(x+10+ordersEnd())/2,b-24,ordersEnd()-x-12,ink);
            drawRect(x+10,b-36,r-10,b-35,mono?0x77000000:0x550f2f5b);
            drawRect(x+10,b-35,r-10,b-34,0x66ffffff);
        }
        super.drawScreen(mx,my,partial);
        if(canSwitchTheme() && mx>=r-41 && mx<r-26 && my>=y+8 && my<y+23)tip=themeTip();
        if(notice>0){
            GL11.glPushAttrib(GL11.GL_DEPTH_BUFFER_BIT);
            GL11.glDisable(GL11.GL_DEPTH_TEST);
            int color=confirmation>0 && !mono?0xffffc983:0xffffffff;
            int lines=fontRendererObj.splitStringWidth(message,w-46);
            int top=y+11;
            drawRect(x+10,top-3,r-26,top+lines+2,mono?0xff151515:0xff1a314a);
            fontRendererObj.drawSplitString(message,x+15,top,w-46,color);
            GL11.glPopAttrib();
        }else if(tip!=null)drawHoveringText(java.util.Arrays.asList(tip.split("\n")),mx,my,fontRendererObj);
    }
}
