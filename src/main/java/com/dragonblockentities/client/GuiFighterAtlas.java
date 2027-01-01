package com.dragonblockentities.client;

import com.dragonblockentities.client.atlas.FighterPreview;
import com.dragonblockentities.client.atlas.AtlasHistory;
import com.dragonblockentities.entity.DbeMobEntity;
import com.dragonblockentities.entity.FighterForms;
import com.dragonblockentities.entity.SelectedRoster;
import com.dragonblockentities.entity.PartyChannel;
import net.minecraft.nbt.NBTTagCompound;
import static com.dragonblockentities.DbeText.tr;
import static com.dragonblockentities.DbeText.text;
import cpw.mods.fml.client.registry.ClientRegistry;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.client.ClientCommandHandler;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

/** The preview is never added to a world. Recruitment is checked and executed on the server. */
public final class GuiFighterAtlas extends RosterGui {
    private static final int LINE=14, BLUE=8046079;
    private static final ResourceLocation ICONS=new ResourceLocation("jinryuumodscore:icons3.png");
    static final String[] TABS={"dbe.ui.atlas","dbe.ui.favorites","dbe.ui.recent"};
    private static final String[] FACETS={"dbe.ui.saga","dbe.ui.universe","dbe.ui.race"};
    private static final String[] STATS={"dbe.ui.hp","dbe.ui.attack"};
    private static final String[] POSES={"dbe.ui.idle","dbe.ui.punch","dbe.ui.charge","dbe.form.transform"};
    private static final int[] HP={100,75,50,25,10};
    public static final class Launcher extends CommandBase {
        final KeyBinding hotkey=new KeyBinding("key.dbe.atlas",Keyboard.KEY_NONE,"Dragon Block Entities");
        boolean requested;
        @Override public String getCommandName(){return "dbebook";}
        @Override public String getCommandUsage(ICommandSender s){return "/dbebook";}
        @Override public int getRequiredPermissionLevel(){return 0;}
        @Override public boolean canCommandSenderUseCommand(ICommandSender s){return true;}
        @Override public void processCommand(ICommandSender s,String[] args){requested=true;}
        @SubscribeEvent public void tick(TickEvent.ClientTickEvent event) {
            if(event.phase!=TickEvent.Phase.END)return;
            Minecraft mc=Minecraft.getMinecraft();
            if(!hotkey.isPressed() && !requested) return;
            requested=false;
            if(mc.thePlayer!=null && mc.theWorld!=null && mc.currentScreen==null)
                mc.displayGuiScreen(new GuiFighterAtlas());
        }
    }
    public static void register() {
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.register(new DbcRosterButton());
        GuiParty.Open team=new GuiParty.Open();
        ClientCommandHandler.instance.registerCommand(team);
        FMLCommonHandler.instance().bus().register(team);
        Launcher launcher=new Launcher();
        ClientRegistry.registerKeyBinding(launcher.hotkey);
        ClientCommandHandler.instance.registerCommand(launcher);
        FMLCommonHandler.instance().bus().register(launcher);
    }

    private final AtlasHistory history = new AtlasHistory();
    private final List<String> favorites = history.favorites(), recent = history.recent();
    private List<AtlasCatalog.Row> shown;
    private AtlasPeriods pages;
    private final int[] filters=new int[3];
    private GuiTextField search;
    private NBTTagCompound requirements;
    private int refreshIn,noticeTime;
    private int listRight,listTop,listBottom,side,centerX,rows;
    private int offset,tab,pose,damage,tick,dragX,scrollGrab=-1;
    private boolean spinning,dragging,loaded,filtering,recruiting,opened;
    private String tooltip,previousTip;
    private long tipSince;
    private String key="goku", notice="";
    private DbeMobEntity preview,partnerPreview;
    private final FighterPreview renderer=new FighterPreview();
    private float angle=8;
    final GuiScreen returnTo;

    public GuiFighterAtlas(){this(null);}
    GuiFighterAtlas(GuiScreen returnTo){this.returnTo=returnTo;}

    @Override public boolean doesGuiPauseGame(){return false;}
    @Override public void initGui() {
        Keyboard.enableRepeatEvents(true);
        super.initGui();
        listRight=x+10+w/3;
        listTop=y+33;
        rows=(h-66)/LINE;
        listBottom=listTop+rows*LINE;
        side=r-10-(w>=360?88:78);
        centerX=(listRight+side)/2;
        dragging=false;
        scrollGrab=-1;
        boolean readFailed=false;
        if(!loaded) {
            try {
                history.load(mc.mcDataDir.toPath().resolve("config/dbe-atlas.txt"));
            } catch(IOException e) { readFailed=true; }
            if(!recent.isEmpty()) key=recent.get(0);
            loaded=true;
        }
        String query=search==null?"":search.getText();
        search=new GuiTextField(fontRendererObj,x+11,y+11,listRight-x-31,17);
        search.setMaxStringLength(50);
        search.setText(query);
        int previous=offset;
        refresh();
        select(key);
        if(readFailed) {
            notice=tr("dbe.ui.read_failed");
            noticeTime=100;
        }
        offset=0;
        move(previous);
        rebuild();
    }
    @Override public void onGuiClosed() {
        opened=false;
        PartyChannel.closeRecruitment();
        Keyboard.enableRepeatEvents(false);
        save();
    }
    private void save() {
        try {
            history.save();
        } catch(IOException e) { notice=tr("dbe.ui.save_failed"); }
    }
    private void refresh() {
        shown=AtlasCatalog.characters(search.getText(),filters,tab==0?null:tab==1?favorites:recent,tab==2);
        offset=0;
        scrollGrab=-1;
    }
    private void open(AtlasCatalog.Row row) {
        select(row.key);
        remember();
    }
    private int indexOf(String id) {
        String name=AtlasCatalog.ALL.get(id).name;
        for(int i=0;i<shown.size();i++)if(shown.get(i).name.equals(name))return i;
        return -1;
    }
    private void reveal() {
        int pos=indexOf(key);
        if(pos>=0 && (pos<offset || pos>=offset+rows)) offset=Math.max(0,Math.min(pos,shown.size()-rows));
    }
    private void changeFilter() {
        refresh();
        int index=indexOf(key);
        if(!shown.isEmpty() && (index<0 || !AtlasCatalog.ALL.get(key).matchFilters(filters)
                || tab==1 && !favorites.contains(key)))
            select(shown.get(Math.max(0,index)).key);
        else {
            updatePages();
            reveal();
        }
    }
    private void updatePages() {
        pages=new AtlasPeriods(key,filters,tab==1?favorites:null);
    }
    private void select(String selected) {
        // Reinitializing the same screen (e.g. a GUI scale change) must not
        // retire a recruitment request that is already on its way to the server.
        if (!opened || !selected.equals(key)) {
            opened=true;
            key=selected;
            resetRequirements();
            noticeTime=0;
            notice="";
        }
        updatePages();
        preview=FighterPreview.create(key,mc);
        tick=0;
        if(!spinning)angle=8;
        if(preview!=null)replay();
        reveal();
    }
    private void remember() {
        history.remember(key);
    }
    private void replay() {
        if(preview==null) return;
        preview.setHealth(preview.getMaxHealth()*HP[damage]/100F);
        preview.cancelAction();
        preview.forms.atlasFinish(false);
        preview.forms.previewWindup(0);
        if(pose==3 && FighterForms.destination(key,"next")==null) pose=0;
        if(pose==3)preview.forms.previewWindup(FighterForms.DURATION);
        if(pose>0 && !preview.forms.returningToBase()) preview.startAction(pose==1?"body_hook":"ki_focus",24);
    }
    @Override public void updateScreen() {
        if(languageChanged()) {
            notice=""; previousTip=null;
            refresh(); reveal(); rebuild();
        }
        search.updateCursorCounter();
        if(noticeTime>0 && --noticeTime==0)notice="";
        if(recruiting) {
            NBTTagCompound reply=PartyChannel.pollRecruitment();
            if(reply!=null && key.equals(reply.getString("recruitKey"))) {
                String base=reply.getString("partnerKey");
                if(!base.isEmpty() && (partnerPreview==null || !base.equals(partnerPreview.currentModelKey())))
                    partnerPreview=FighterPreview.create(base,mc);
                if(base.isEmpty()) partnerPreview=null;
                requirements=reply;
                if(reply.getBoolean("joined")) {
                    remember();
                    notice=tr("dbe.recruit.joined",text(AtlasCatalog.ALL.get(key).name));
                    noticeTime=60;
                } else if(reply.hasKey("dbeResult") || !reply.getString("message").isEmpty()) {
                    notice=reply.hasKey("dbeResult")?text(reply.getString("dbeResult")):tr(reply.getString("message"));
                    noticeTime=60;
                }
                rebuild();
            }
            if(--refreshIn<=0) {
                PartyChannel.send(PartyChannel.CHECK,0,key);
                refreshIn=20;
            }
        }
        if(recruiting && partnerPreview!=null) partnerPreview.ticksExisted++;
        if(preview==null)return;
        preview.ticksExisted++;
        if(spinning) angle+=1.20F;
        boolean finish=pose==3;
        tick=(tick+1)%(finish ? FighterForms.DURATION+FighterForms.FINISH_TICKS+6 : 40);
        if(tick==0 && pose>0) replay();
        if(finish)preview.forms.previewWindup(FighterForms.DURATION-tick);
        if(tick==(pose==1?13:24)) preview.cancelAction();
        if(finish && tick==FighterForms.DURATION) preview.forms.atlasFinish(true);
    }
    private String fit(String s,int width) {
        return fontRendererObj.getStringWidth(s)<=width?s:fontRendererObj.trimStringToWidth(s,width-8)+"…";
    }
    private void fittedLabel(String s,int space,int anchor,int top,boolean centered) {
        fitLabel(s,space,anchor,top,centered,ink,false);
    }
    private void label(String s,int left,int top) {
        fontRendererObj.drawString(s,left,top,ink);
    }
    private void shadow(String s,int left,int top,int color) {
        fontRendererObj.drawStringWithShadow(s,left,top,color);
    }
    private void value(String s,int left,int top,boolean highlight) {
        fontRendererObj.drawString(s,left,top,highlight?emphasis:ink);
    }
    private boolean inside(int mx,int my,int x0,int y0,int x1,int y1) {
        return mx>=x0 && mx<x1 && my>=y0 && my<y1;
    }
    private boolean filtered() {
        return filters[0]+filters[1]+filters[2]!=0;
    }
    private void rebuild() {
        navigation(tab+1);
        boolean canClear=filtered() || !search.getText().isEmpty();
        search.width=listRight-x-(canClear?31:12);
        if(canClear)arrow(5,listRight-15,y+12,"x");
        int foot=b-29;
        int left=x+10;
        int span=listRight-left;
        if(filtering) {
            for(int i=0;i<3;i++)
                button(10+i,left,listTop+13+36*i,span,text(AtlasCatalog.FILTERS[i][filters[i]]),filters[i]==0?0xffffff:BLUE);
            button(7,left,listBottom-21,span,tr("dbe.ui.reset"),0xffffff);
        }
        int filterWidth=span/2;
        button(8,listRight-filterWidth,foot,filterWidth,filtering?tr("dbe.ui.done"):filtered()?tr("dbe.ui.filtered"):tr("dbe.ui.filter"),filtering||filtered()?BLUE:0xffffff);
        if(!recruiting && (pages.multiple() || pages.hasLooks())) {
            arrow(20,listRight+5,y+19,"<");
            arrow(21,side-20,y+19,">");
        }
        if(!recruiting && pages.multiple() && pages.hasLooks()) {
            arrow(22,listRight+5,y+36,"<");
            arrow(23,side-20,y+36,">");
        }
        int half=(side-listRight-14)/2;
        if(!recruiting) button(30,centerX-half-1,foot,half,spinning?tr("dbe.ui.pause"):tr("dbe.ui.rotate"),0xffffff);
        if(!recruiting) button(33,centerX+1,foot,half,favorites.contains(key)?tr("dbe.ui.unfavorite"):tr("dbe.ui.favorite"),favorites.contains(key)?0xffdd66:0xffffff);
        int sw=r-10-side;
        if(recruiting) {
            if(requirements!=null && requirements.getBoolean("ready"))
                button(61,side,foot-23,sw,requirements.getInteger("cost")>0?tr("dbe.ui.pay"):tr("dbe.ui.confirm_recruit"),0x80e68b);
        } else {
            button(31,side,foot-46,sw,tr("dbe.ui.pose")+"  "+tr(POSES[pose]),0xffffff);
            button(32,side,foot-23,sw,tr("dbe.ui.wear",HP[damage]),0xffffff);
        }
        button(34,side,foot,sw,recruiting?tr("dbe.ui.profile"):tr("dbe.ui.recruit"),BLUE);
    }
    private GuiButton buttonAt(int mx,int my) {
        for(Object o:buttonList) {
            GuiButton btn=(GuiButton)o;
            if(btn.visible && btn.enabled && inside(mx,my,btn.xPosition,btn.yPosition,
                    btn.xPosition+btn.width,btn.yPosition+btn.height))return btn;
        }
        return null;
    }

    private int thumbHeight() {
        return Math.max(6,(listBottom-listTop)*rows/shown.size());
    }
    private int thumbTop() {
        return listTop+(listBottom-listTop-thumbHeight())*offset/(shown.size()-rows);
    }
    private int rowAt(int mx,int my) {
        if(filtering || !inside(mx,my,x+10,listTop,listRight-6,listBottom))return -1;
        int index=offset+(my-listTop)/LINE;
        return index<shown.size()?index:-1;
    }
    private void drawRoster(int mx,int my) {
        int left=x+10;
        search.drawTextBox();
        if(search.getText().isEmpty() && !search.isFocused())
            fontRendererObj.drawString(tr("dbe.ui.search"),left+5,y+16,0xa0a0a0);
        label(tr("dbe.ui.count",shown.size()),left+2,b-23);
        if(inside(mx,my,left,b-29,left+(listRight-left)/2,b-9))
            tooltip=tr("dbe.ui.total",AtlasCatalog.GROUPS.size(),AtlasCatalog.ALL.size());
        if(filtering) {
            for(int i=0;i<3;i++)label(tr(FACETS[i]),left+2,listTop+2+36*i);
            return;
        }
        drawRect(left,listTop,listRight,listBottom,mono?0xff212121:0xb8000000);
        if(shown.isEmpty()) {
            String empty=filtered()||!search.getText().isEmpty()?tr("dbe.ui.empty"):tab==1?tr("dbe.ui.no_favorites"):tr("dbe.ui.no_history");
            shadow(empty,(left+listRight-fontRendererObj.getStringWidth(empty))/2,listTop+12,0xcccccc);
            return;
        }
        int focus=rowAt(mx,my);
        String selectedName=AtlasCatalog.ALL.get(key).name;
        for(int i=offset;i<shown.size() && i<offset+rows;i++) {
            AtlasCatalog.Row row=shown.get(i);
            int top=listTop+LINE*(i-offset);
            int end=listRight-6;
            boolean selected=row.name.equals(selectedName);
            if(mono && focus==i && !selected)drawRect(left,top,end,top+LINE,0xff494949);
            if(selected) {
                drawRect(left,top,end,top+LINE,0xffeeeeee);
                drawRect(left+1,top+1,end-1,top+LINE-1,0xff111111);
            }
            int color=mono?0xffffff:focus==i?0x55ff55:selected?0xffff55:0xffffff;
            int stop=end-4;
            for(String fav:favorites)if(row.name.equals(AtlasCatalog.ALL.get(fav).name)) {
                stop-=8;
                shadow("*",stop,top+4,mono?0xffffff:0xffcc33);
                break;
            }
            shadow(fit(text(row.name),stop-left-4),left+4,top+3,color);
            if(focus==i)tooltip=text(row.entry.section)+"  "+text(row.name)+"\n§7"+AtlasText.title(row.key);
        }
        if(shown.size()>rows) {
            drawRect(listRight-5,listTop,listRight,listBottom,0x70000000);
            int p=thumbTop();
            drawRect(listRight-5,p,listRight,p+thumbHeight(),0xffaaaaaa);
            drawRect(listRight-5,p,listRight-1,p+thumbHeight()-1,0xffffffff);
        }
    }
    private String statText(double stat) {
        return Math.abs(stat-Math.rint(stat))<0.001?Long.toString(Math.round(stat)):
                String.format(AtlasText.spanish()?java.util.Locale.forLanguageTag("es"):java.util.Locale.ROOT,"%.1f",stat);
    }
    private void requirementLine(String caption,int left,int width,int top,boolean highlight) {
        int pixels=fontRendererObj.getStringWidth(caption);
        fitLabel(caption,width,left+Math.min(pixels,width),top,false,highlight?emphasis:ink,false);
    }
    private void drawCost(int left,int width,int percent) {
        int align=requirements.getInteger("alignment");
        int price=requirements.getInteger("cost");
        String current=align<0 || align>100?"--":""+align;
        String rating=percent>999?"999+":""+percent;
        String line=tr("dbe.recruit.rating",rating);
        // The threshold must stay visible even at GUI scale 1. A long
        // translation can put the number on a separate line.
        if(fontRendererObj.getStringWidth(line)>width) {
            label(tr("dbe.ui.power"),left,y+70);
            value(rating+"% / 100%",left,y+80,percent>=100);
        } else value(line,left,y+75,percent>=100);
        requirementLine(tr("dbe.recruit.evil"),left,width,y+91,true);
        requirementLine(tr("dbe.recruit.alignment",current),left,width,y+102,false);
        requirementLine(tr("dbe.recruit.cost",price),left,width,y+113,true);
        requirementLine(tr("dbe.recruit.balance",requirements.getInteger("balance")),left,width,y+124,false);
        requirementLine(tr("dbe.recruit.manual"),left,width,y+135,false);
    }
    private void drawRequirements() {
        int left=side+1, width=r-left-10;
        if(requirements==null) {
            label(tr("dbe.ui.loading"),left,y+36);
            return;
        }
        if(requirements.getBoolean("disabled")) {
            fitLabel(tr("dbe.party.disabled"),width,left+width/2,y+55,true,emphasis,false);
            return;
        }
        boolean mapped=requirements.hasKey("mission");
        boolean sideStory=requirements.hasKey("sideGoal");
        String title=AtlasText.storyTitle(requirements.getString(sideStory?"sideGoal":"title"),AtlasCatalog.ALL.get(key).name);
        String saga=tr(sideStory?"dbe.recruit.side":"dbe.recruit.story");
        label(fit(mapped?saga+" #"+requirements.getInteger("mission"):tr("dbe.recruit.missing",saga),width),left,y+30);
        if(mapped) {
            if(fontRendererObj.getStringWidth(title)<=width) {
                value(title,left,y+45,true);
            } else {
                // Break at a complete word where possible. The full title also
                // stays in the hover text, including for long custom missions.
                String first=fontRendererObj.trimStringToWidth(title,width);
                int end=first.length();
                if(end<title.length() && title.charAt(end)!=' ' && first.lastIndexOf(' ')>0)
                    end=first.lastIndexOf(' ');
                value(title.substring(0,end),left,y+40,true);
                requirementLine(title.substring(end).trim(),left,width,y+50,true);
            }
            label(requirements.getBoolean("cleared")?tr("dbe.ui.complete"):tr("dbe.ui.incomplete"),left,y+60);
        }
        if(!mapped) {
            label(tr("dbe.ui.unavailable"),left,y+50);
            return;
        }
        int percent=requirements.getInteger("percent");
        if(requirements.getInteger("cost")>0) {
            drawCost(left,width,percent);
            fitLabel(text(requirements.getString("status")),width,left+width/2,b-66,true,emphasis,false);
            return;
        }
        label(tr("dbe.ui.power"),left,y+78);
        value((percent>9999?"9999+":""+percent)+"% / 100%",left,y+91,percent>=100);
        requirementLine(tr("dbe.recruit.manual"),left,width,y+111,false);
        fitLabel(text(requirements.getString("status")),width,left+width/2,b-68,true,emphasis,false);
    }
    private void drawProfile(AtlasCatalog info) {
        int right=r-(canSwitchTheme()?44:26);
        String caption=recruiting?tr("dbe.ui.recruitment"):tr("dbe.ui.fighter");
        boolean icon=!mono && r-side>=96 && fontRendererObj.getStringWidth(caption)<=right-side-18;
        if(icon){
            GL11.glColor4f(1,1,1,1);
            mc.getTextureManager().bindTexture(ICONS);
            drawTexturedModalRect(side,y+8,112,0,16,16);
        }
        int left=side+(icon?18:1);
        fitLabel(caption,right-left,left+Math.min(right-left,fontRendererObj.getStringWidth(caption)),y+12,false,ink,false);
        if(recruiting) {
            drawRequirements();
            return;
        }
        int stride=(h-114)/5;
        for(int i=0;i<5;i++) {
            int top=y+35+i*stride;
            String name=tr(i<3?FACETS[i]:STATS[i-3]);
            String value=i<3?text(AtlasCatalog.FILTERS[i][i==0?info.saga:i==1?info.universe:info.race]):
                    preview==null?"-":i==3?""+(int)preview.getProfile().maxHealth:""+(int)preview.getProfile().attackDamage;
            int space=r-side-12;
            if(!AtlasText.chinese() && i==1 && info.universe>=1 && info.universe<=12) value=""+info.universe;
            boolean stacked=i<3 && fontRendererObj.getStringWidth(name+"  "+value)>space;
            label(name,side+1,top-(stacked?5:0));
            if(stacked) fittedLabel(value,space,r-11,top+5,false);
            else value(value,r-11-fontRendererObj.getStringWidth(value),top,i>=3);
        }
    }
    private int previewTop() {return y+(recruiting || pages.multiple()?52:36);}
    private boolean overModel(int mx,int my) {
        return inside(mx,my,listRight+2,previewTop(),side-2,b-31);
    }
    private void selector(String text,int top,int page,int count) {
        int space=side-listRight-(count>1?42:8);
        String suffix=count>1?"  "+page+"/"+count:"";
        if(fontRendererObj.getStringWidth(text+suffix)>space)suffix="";
        fittedLabel(text+suffix,space,centerX,top+3,true);
    }
    private void drawFighter(AtlasCatalog info,int mx,int my,float partial) {
        int width=side-listRight;
        String name=fit(text(info.name),width-8);
        value(name,centerX-fontRendererObj.getStringWidth(name)/2,y+8,true);
        if(recruiting) {
            if(requirements!=null && requirements.getBoolean("disabled")) return;
            if(requirements==null || partnerPreview==null) {
                selector(requirements==null?tr("dbe.ui.loading"):requirements.hasKey("sideGoal")?tr("dbe.ui.no_side"):tr("dbe.ui.no_story"),y+19,1,1);
                return;
            }
            String rawForms=requirements.getString("forms");
            String[] forms=rawForms.isEmpty()?new String[0]:rawForms.split("、");
            for(int i=0;i<forms.length;i++)forms[i]=text(forms[i]);
            boolean locked=!requirements.getBoolean("cleared");
            int mission=requirements.getInteger("nextMission");
            String next=requirements.hasKey("nextMission")?
                    tr("dbe.recruit.next",mission,text(requirements.getString("nextUnlock"))):"";
            selector(text(requirements.getString("era")),y+19,1,1);
            String caption=forms.length==0?(next.isEmpty()?tr("dbe.ui.initial"):tr("dbe.recruit.next_short",mission)):
                    tr("dbe.recruit.unlocked",String.join(AtlasText.chinese()?"、":", ",forms));
            if(fontRendererObj.getStringWidth(caption)>width-8 && forms.length>0)
                caption=tr("dbe.recruit.unlocked",forms[forms.length-1]);
            selector(locked?tr("dbe.ui.not_recruited"):caption,y+33,1,1);
            if(inside(mx,my,listRight+2,y+6,side-2,previewTop()))
                tooltip=AtlasText.title(requirements.getString("partnerKey"))
                    +(forms.length==0?"":"\n§a"+tr("dbe.recruit.unlocked",String.join("\n§a  ",forms)))
                    +(next.isEmpty()?"":"\n§e"+next)
                    +AtlasText.lockedForms(requirements.getString("lockedForms"));
        } else drawGalleryTitle(info,mx,my);
        DbeMobEntity actor=recruiting?partnerPreview:preview;
        if(actor!=null) {
            boolean risk=recruiting && requirements!=null && requirements.getBoolean("berserk");
            if(recruiting && requirements!=null && requirements.hasKey("partnerHp")) {
                selector(tr("dbe.ui.hp")+"  "+statText(requirements.getDouble("partnerHp")),b-32,1,1);
                selector(tr("dbe.ui.attack")+"  "+statText(requirements.getDouble("partnerAtk")),b-20,1,1);
                if(inside(mx,my,listRight+2,b-32,side-2,b-5)) {
                    if(requirements.hasKey("statReference")) {
                        tooltip=tr("dbe.recruit.base",AtlasText.reference(requirements.getString("statReference")));
                        if(requirements.hasKey("statMission"))
                            tooltip+="\n§7"+tr("dbe.recruit.reference",requirements.getInteger("statMission"));
                    } else tooltip=requirements.hasKey("statMission")?
                            tr("dbe.recruit.stats",requirements.getInteger("statMission")):tr("dbe.ui.starting_stats");
                }
                if(risk) {
                    String warning=tr("dbe.ui.danger");
                    drawRect(listRight+3,b-47,side-3,b-34,mono?0xff222222:0xff702320);
                    fitLabel(warning,width-8,centerX,b-45,true,mono?0xffffff:0xffffcb,true);
                }
            }
            int feet=risk?b-54:b-37;
            int radius=Math.min(32,width/4);
            drawRect(centerX-radius,feet-1,centerX+radius,feet+2,0x38000000);
            drawRect(centerX-radius+6,feet-2,centerX+radius-6,feet+3,0x28000000);
            SelectedRoster.Look next=!recruiting && pose==3?SelectedRoster.get(FighterForms.destination(key,"next")):null;
            renderer.draw(this,actor,angle+(spinning?1.20F*partial:0),next,centerX,feet,feet-previewTop(),
                    listRight+1,previewTop(),side-1,feet+5,partial,false);
        }
    }
    private void drawGalleryTitle(AtlasCatalog info,int mx,int my) {
        AtlasPeriods.Period period=pages.period();
        String detail=info.detail;
        if(pages.multiple()) {
            selector(AtlasText.translated(period.title),y+19,pages.number(),pages.size());
            if(detail.startsWith(period.title+" "))detail=detail.substring(period.title.length()+1);
            if(detail.equals(period.title))detail="";
        }
        if(!detail.isEmpty() || period.looks.size()>1)
            selector(detail.isEmpty()?tr("dbe.form.base"):AtlasText.translated(detail),y+(pages.multiple()?36:19),
                    period.looks.indexOf(key)+1,period.looks.size());
        if(inside(mx,my,listRight+20,y+6,side-20,previewTop()))
            tooltip=AtlasText.title(key)+"\n§7"+key;
    }
    @Override public void drawScreen(int mouseX,int mouseY,float partial) {
        tooltip=null;
        drawDefaultBackground();
        drawWindow();
        drawRoster(mouseX,mouseY);
        AtlasCatalog info=AtlasCatalog.ALL.get(key);
        drawFighter(info,mouseX,mouseY,partial);
        drawProfile(info);
        super.drawScreen(mouseX,mouseY,partial);
        GL11.glColor4f(1,1,1,1);
        GuiButton active=buttonAt(mouseX,mouseY);
        if(active!=null) {
            int id=active.id;
            if(id==THEME)tooltip=themeTip();
            if(id==5)tooltip=tr("dbe.ui.clear");
            if(id>=10 && id<=12 || id==31)tooltip=tr("dbe.ui.prev_next");
            if(id==20 || id==21)tooltip=pages.multiple()?tr("dbe.ui.change_era"):tr("dbe.ui.change_look");
            if(id==22 || id==23)tooltip=tr("dbe.ui.change_outfit");
            if(id==32)tooltip=tr("dbe.ui.wear_only");
            if(id==34 && !recruiting)tooltip=tr("dbe.ui.recruit_tip");
            if(id==61)tooltip=(requirements.getInteger("cost")>0?
                    tr("dbe.recruit.charge",requirements.getInteger("cost"))+"\n":"")
                    +(requirements.getBoolean("berserk")?tr("dbe.recruit.warning")+"\n":"")
                    +tr("dbe.recruit.growth");
        }
        if(recruiting && requirements!=null && inside(mouseX,mouseY,side,y+27,r-8,b-48)){
            String raw=requirements.getString(requirements.hasKey("sideGoal")?"sideGoal":"title");
            String status=text(requirements.getString("status"));
            tooltip=(raw.isEmpty()?"":AtlasText.storyTitle(raw,AtlasCatalog.ALL.get(key).name)+"\n§7")+status;
            if(requirements.getInteger("cost")>0) {
                tooltip+="\n§7"+tr("dbe.recruit.rating",requirements.getInteger("percent"))
                        +"\n§7"+tr("dbe.recruit.cost",requirements.getInteger("cost"))
                        +"\n§7"+tr("dbe.recruit.balance",requirements.getInteger("balance"));
            }
        }
        if(!notice.isEmpty())shadow(notice,r-10-fontRendererObj.getStringWidth(notice),y-11,mono?0xffffff:0xffaa55);
        if(!java.util.Objects.equals(tooltip,previousTip)) {
            previousTip=tooltip;
            tipSince=Minecraft.getSystemTime();
        }
        if(tooltip!=null && !dragging && scrollGrab<0 && Minecraft.getSystemTime()-tipSince>350)
            drawHoveringText(java.util.Arrays.asList(tooltip.split("\n")),mouseX,mouseY,fontRendererObj);
    }

    void openFromParty(int page) {
        recruiting=page==72;
        tab=recruiting?0:page-1;
        filtering=false;
        resetRequirements();
        changeFilter();
        rebuild();
    }
    private void resetRequirements() {
        requirements=null;
        refreshIn=0;
        partnerPreview=null;
        if(recruiting) PartyChannel.openRecruitment(key);
        else PartyChannel.closeRecruitment();
    }
    private void move(int amount) {offset=Math.max(0,Math.min(shown.size()-rows,offset+amount));}
    private void choose(int direction,boolean withinPeriod) {
        if(recruiting) return;
        String next=pages.step(key,direction,withinPeriod);
        if(next.equals(key))return;
        select(next);
        remember();
    }
    private void scrollTo(int my) {
        int travel=listBottom-listTop-thumbHeight();
        int thumb=Math.max(0,Math.min(travel,my-listTop-scrollGrab));
        offset=Math.round((shown.size()-rows)*(float)thumb/travel);
    }
    @Override protected void mouseClicked(int mx,int my,int button) {
        if(button>1)return;
        search.mouseClicked(mx,my,button);
        if(button==0 && !filtering && shown.size()>rows && inside(mx,my,listRight-6,listTop,listRight,listBottom)) {
            int hit=my-thumbTop();
            scrollGrab=hit>=0 && hit<thumbHeight()?hit:thumbHeight()/2;
            scrollTo(my);
            return;
        }
        int index=rowAt(mx,my);
        if(button==0 && index>=0) {
            open(shown.get(index));
            rebuild();
            return;
        }
        GuiButton active=buttonAt(mx,my);
        if(active==null) {
            if(button==0 && overModel(mx,my)){
                dragging=true;
                dragX=mx;
                spinning=false;
                rebuild();
            }
            return;
        }
        int id=active.id;
        if(button==1 && !(id>=10 && id<=12 || id==31 || id==32))return;
        active.func_146113_a(mc.getSoundHandler());
        int dir=button==1?-1:1;
        notice="";
        if(id==THEME){if(!cycleTheme())notice=tr("dbe.ui.theme_failed");}
        else if(id>=1 && id<=3) {
            filtering=false;
            tab=id-1;
            changeFilter();
        } else if(id==4){mc.displayGuiScreen(returnTo);return;}
        else if(id==5){search.setText("");java.util.Arrays.fill(filters,0);filtering=false;changeFilter();}
        else if(id==7){java.util.Arrays.fill(filters,0);changeFilter();}
        else if(id==8)filtering=!filtering;
        else if(id>=10 && id<=12) {
            int i=id-10,n=AtlasCatalog.FILTERS[i].length;
            filters[i]=(filters[i]+dir+n)%n;
            changeFilter();
        } else if(id>=20 && id<=23)choose((id&1)==0?-1:1,id>=22);
        else if(id==30)spinning=!spinning;
        else if(id==31) {
            int count=FighterForms.destination(key,"next")==null ? POSES.length-1 : POSES.length;
            pose=(pose+dir+count)%count;
            tick=0;replay();
        }
        else if(id==32) {damage=(damage+dir+HP.length)%HP.length;tick=0;replay();}
        else if(id==33) {
            history.toggle(key);
            if(tab==1)changeFilter();
            save();
        } else if(id==70){mc.displayGuiScreen(new GuiParty(this));return;}
        else if(id==34) {
            recruiting=!recruiting;
            resetRequirements();
        } else if(id==61 && recruiting && requirements!=null && requirements.getBoolean("ready")) {
            int quote=requirements.getInteger("quote");
            resetRequirements();
            refreshIn=20;
            PartyChannel.send(PartyChannel.RECRUIT,quote,key);
        }
        rebuild();
    }
    @Override protected void mouseClickMove(int mx,int my,int button,long elapsed) {
        if(scrollGrab>=0 && shown.size()>rows)scrollTo(my);
        if(dragging){angle+=(mx-dragX)*1.8F;dragX=mx;}
    }
    @Override protected void mouseMovedOrUp(int mx,int my,int button){
        dragging=false;
        scrollGrab=-1;
    }
    @Override public void handleMouseInput() {
        super.handleMouseInput();
        int delta=Mouse.getEventDWheel();
        if(delta==0 || scrollGrab>=0)return;
        int mx=Mouse.getEventX()*width/mc.displayWidth;
        int my=height-Mouse.getEventY()*height/mc.displayHeight-1;
        if(!filtering && inside(mx,my,x+10,listTop,listRight,listBottom))move(delta>0?-3:3);
        else if(inside(mx,my,listRight+2,y+19,side-2,b-31)){
            boolean within=pages.multiple() && my>=y+36 && my<previewTop();
            choose(delta>0?-1:1,within || isShiftKeyDown());
            rebuild();
        }
    }
    @Override protected void keyTyped(char ch,int code) {
        if(code==Keyboard.KEY_ESCAPE){
            search.setFocused(false);
            notice="";
            if(filtering)filtering=false;
            else if(recruiting){recruiting=false;resetRequirements();}
            else {mc.displayGuiScreen(returnTo);return;}
            rebuild();
            return;
        }
        if(code==Keyboard.KEY_RETURN || code==Keyboard.KEY_NUMPADENTER){
            if(search.isFocused()&&!shown.isEmpty()){filtering=false;open(shown.get(0));rebuild();}
            search.setFocused(false);
            return;
        }
        if(code==Keyboard.KEY_TAB){
            search.setFocused(!search.isFocused());
            return;
        }
        if(search.isFocused()){
            String old=search.getText();
            search.textboxKeyTyped(ch,code);
            if(!old.equals(search.getText())) {
                filtering=false;
                refresh();
                rebuild();
                notice="";
            }
            return;
        }
        if(code==Keyboard.KEY_LEFT || code==Keyboard.KEY_RIGHT || code==Keyboard.KEY_UP || code==Keyboard.KEY_DOWN) {
            choose(code==Keyboard.KEY_LEFT || code==Keyboard.KEY_UP?-1:1,code==Keyboard.KEY_UP || code==Keyboard.KEY_DOWN);
            rebuild();
        }
        if(!filtering && (code==Keyboard.KEY_PRIOR || code==Keyboard.KEY_NEXT))move(code==Keyboard.KEY_PRIOR?-rows:rows);
    }
}
