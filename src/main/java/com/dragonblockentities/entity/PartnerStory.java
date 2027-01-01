package com.dragonblockentities.entity;

import com.dragonblockentities.roster.LookCatalog;
import JinRyuu.JRMCore.JRMCoreM;
import JinRyuu.JRMCore.JRMCoreMsn;
import JinRyuu.JRMCore.JRMCoreMsnBundle;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.nbt.NBTTagCompound;

/** A roster key identifies the person only. The owner's TV story chooses the era and combat forms. */
final class PartnerStory {
    private static final String MAIN="mainDBC";
    private static final Map<String,PartnerStory> PEOPLE=read();
    final String name, id;
    final RecruitTerms terms=new RecruitTerms();
    private final List<Node> nodes=new ArrayList<>();

    private final String saga,killTarget,unlockText;

    private PartnerStory(String[] row, String id) {
        this.id = id;
        name=row[0];
        saga=row.length==9?row[6]:MAIN;
        killTarget=row.length==9?row[7]:"";
        unlockText=row.length==9?row[8]:"";
    }

    static String person(LookCatalog.Look look) {
        return com.dragonblockentities.DbeText.fighterName(look.fighter.partyId);
    }

    static PartnerStory forKey(String key) {
        LookCatalog.Look look=LookCatalog.get(key);
        return look==null?null:PEOPLE.get(look.fighter.partyId);
    }

    // Main story chapters end after the epilogue. A repeatable side story
    // reaches its restart screen on either victory route, even if a branch
    // is physically stored after that screen in the mission list.
    private static final class ChapterEnd {
        final String saga,title;
        final int id;
        ChapterEnd(String saga,int id,String title) {
            this.saga=saga;
            this.id=id;
            this.title=title;
        }

        boolean cleared(String sync,String versions) {
            JRMCoreMsnBundle bundle=JRMCoreM.missions.get(saga);
            if(bundle==null || bundle.getMissions()==null) return false;
            String current=field(sync,saga,1);
            boolean completed=field(versions,saga,4).matches("[1-9][0-9]*");
            boolean passed=false;
            for(JRMCoreMsn m:bundle.getMissions()) {
                if(m==null) continue;
                boolean active=current.equals(Integer.toString(m.getId()));
                if(m.getId()==id && m.getSubtitle()!=null && !m.getSubtitle().isEmpty()
                        && title.equals(m.getSubtitle().get(0))) {
                    if(completed) return true;
                    if(!MAIN.equals(saga)) return active;
                    passed=true;
                } else if(active && passed) return true;
            }
            return false;
        }
    }

    static final class Node {
        final int id,slot;
        final String title,key,label;
        final char kind;
        final String chapter;
        final ChapterEnd end,alternate;
        Node(String[] row,int slot) {
            this.slot=slot;
            id=Integer.parseInt(row[1]);
            title=row[2];
            kind=row[3].charAt(0);
            key=row[4];
            label=row[5];
            boolean chapterForm=row.length==8 || row.length==11;
            chapter=chapterForm?row[7]:"";
            end=chapterForm?new ChapterEnd(row[6],id,title):null;
            alternate=row.length==11?new ChapterEnd(row[8],Integer.parseInt(row[9]),row[10]):null;
        }
    }

    private static Map<String,PartnerStory> read() {
        Map<String,PartnerStory> people=new HashMap<>();
        InputStream stream=PartnerStory.class.getResourceAsStream("/assets/dragonblockentities/recruit.tsv");
        if(stream==null) throw new IllegalStateException("Missing DBE recruitment table");
        try(BufferedReader in=new BufferedReader(new InputStreamReader(stream,StandardCharsets.UTF_8))) {
            String line;
            int lineNumber=0;
            while((line=in.readLine())!=null) {
                lineNumber++;
                if(line.isEmpty() || line.startsWith("#")) continue;
                String[] row=line.split("\t",-1);
                boolean chapterForm=row.length==8 || row.length==11;
                if((row.length!=6 && row.length!=9 && !chapterForm) || !row[3].matches("[BCF]") ||
                        chapterForm && (!"F".equals(row[3]) || row[6].isEmpty() || row[7].isEmpty()))
                    throw new IllegalArgumentException(line);
                if(row.length==9 && (people.containsKey(row[0]) || row[6].isEmpty() ||
                        row[7].isEmpty() || row[8].isEmpty())) throw new IllegalArgumentException(line);
                LookCatalog.Look look = LookCatalog.get(row[4]);
                if (look == null || !row[0].equals(person(look)))
                    throw new IllegalArgumentException("recruit.tsv:" + lineNumber + " owner mismatch for " + row[4]);
                PartnerStory story = people.computeIfAbsent(row[0], name -> new PartnerStory(row, look.fighter.partyId));
                Node node=new Node(row,story.nodes.size());
                if(node.slot>=EntitySync.STORY_CAPACITY || node.slot==0 && node.kind!='B')
                    throw new IllegalArgumentException("recruit.tsv:"+lineNumber+" invalid node "+
                            (node.slot+1)+"/"+EntitySync.STORY_CAPACITY+" for "+story.name+" ["+node.key+"]");
                story.nodes.add(node);
            }
            RecruitTerms.load(people);
        } catch(IOException ex) {
            throw new IllegalStateException("Cannot read DBE recruitment table",ex);
        }
        // The quest and price files keep their historical names. All runtime lookups use IDs.
        Map<String,PartnerStory> byId = new HashMap<>();
        for (PartnerStory story : people.values()) {
            if (byId.put(story.id, story) != null) throw new IllegalArgumentException("Duplicate story " + story.id);
        }
        return byId;
    }

    Node node(int slot) { return slot>=0 && slot<nodes.size()?nodes.get(slot):null; }
    Node saved(String key,int slot) {
        Node exact=node(slot);
        if(exact!=null && exact.key.equals(key)) return exact;
        for(Node n:nodes) if(n.key.equals(key)) return n;
        return null;
    }

    private static String field(String text,String saga,int index) {
        for(String entry:text.split(";")) {
            String[] parts=entry.split(",");
            if(parts.length>index && saga.equals(parts[0])) return parts[index];
        }
        return "";
    }

    // DBC stores one objective flag per slot. "start" and "dim2" also set flags,
    // so only the kill for this particular enemy can unlock before reward claim.
    private int killField(JRMCoreMsn mission) {
        if(mission.getObjectives()!=null) for(List<String> group:mission.getObjectives()) {
            if(group==null) continue;
            for(int i=0;i<group.size();i++) {
                String objective=group.get(i);
                if(objective!=null && objective.startsWith("kill;") && (objective+";").contains(";N"+killTarget+";"))
                    return JRMCoreM.SYNC_COND_data(i);
            }
        }
        return -1;
    }

    static final class Progress {
        final List<Node> available=new ArrayList<>();
        final RecruitTerms.Rates rates=new RecruitTerms.Rates();
        Node next;
        Node base() { return available.get(0); }
        int index(String key) {
            for(int i=0;i<available.size();i++) if(available.get(i).key.equals(key)) return i;
            return -1;
        }
        // Independent chapter rewards share a power tier. Unlocking one
        // does not change the stats of another form that is already active.
        int statStep(int index) {
            while(index>0 && available.get(index).end!=null && available.get(index-1).end!=null) index--;
            return index;
        }
        Node destination(String key,String order,boolean revert) {
            int i=index(key),n=index(order);
            if("next".equals(order)||"chain".equals(order)) n=i+1;
            if("prev".equals(order)) n=i-1;
            if("base".equals(order)) n=0;
            return i<0 || n<0 || n>=available.size() || n==i || n<i && !revert ? null : available.get(n);
        }
    }

    // Compare the position in the live mission list, never its ID. Patch missions
    // (631..634, 13199, etc.) can be inserted between two consecutive IDs.
    Progress resolve(EntityPlayer player,NBTTagCompound out) {
        if(out!=null && !MAIN.equals(saga)) out.setString("sideGoal",unlockText);
        JRMCoreMsnBundle bundle=JRMCoreM.missions==null?null:JRMCoreM.missions.get(saga);
        if(bundle==null || bundle.getMissions()==null) return null;
        NBTTagCompound saved=player.getEntityData().getCompoundTag(EntityPlayer.PERSISTED_NBT_TAG);
        String sync=saved.getString("JRMCmissionSync");
        String versions=saved.getString("JRMCmissionSyncVers");
        String current=field(sync,saga,1);
        boolean complete=field(versions,saga,4).matches("[1-9][0-9]*");
        boolean before=true,found=false;
        Progress result=new Progress();
        // The unlock and the stat source can belong to different sagas.
        JRMCoreMsnBundle main=MAIN.equals(saga)?bundle:JRMCoreM.missions.get(MAIN);
        terms.resolveBasis(main==null?null:main.getMissions(),result.rates);
        for(JRMCoreMsn mission:bundle.getMissions()) {
            if(mission==null) continue;
            boolean active=current.equals(Integer.toString(mission.getId()));
            if(!complete && before && active) before=false;
            if(mission.getSubtitle()==null || mission.getSubtitle().isEmpty()) continue;
            boolean cleared=before;
            if(!killTarget.isEmpty() && mission.getId()==nodes.get(0).id) {
                int flag=killField(mission);
                if(flag<0) return null;
                if(active && "1".equals(field(sync,saga,flag))) cleared=true;
            }
            if(before || !found && mission.getId()==nodes.get(0).id) terms.visit(mission,result.rates);
            for(Node n:nodes) {
                if(n.end!=null || n.id!=mission.getId() || !n.title.equals(mission.getSubtitle().get(0))) continue;
                if(n.slot==0) {
                    if(found) continue;
                    found=true;
                    if(out!=null) {
                        out.setInteger("mission",n.id);
                        out.setString("title",n.title);
                    }
                }
                if(!found) continue;
                if(!cleared) {
                    if(result.next==null) result.next=n;
                    continue;
                }
                if(n.kind=='B') result.available.clear();
                if(n.kind=='C' && !result.available.isEmpty()) result.available.remove(0);
                if(n.kind!='F') result.available.add(0,n);
                else if(!result.available.contains(n)) result.available.add(n);
            }
        }
        if(!found) return null;
        if(before && !complete) result.available.clear(); // absent or unknown current mission
        // A form can come from a different saga, but it never unlocks the
        // person. Keep permanent node slots even when chapters finish out of order.
        if(!result.available.isEmpty()) {
            for(Node n:nodes) {
                if(n.end==null) continue;
                if(n.end.cleared(sync,versions) || n.alternate!=null && n.alternate.cleared(sync,versions))
                    result.available.add(n);
                else if(out!=null) {
                    String previous=out.getString("lockedForms");
                    out.setString("lockedForms",previous+(previous.isEmpty()?"":"\n")+n.label+" · 通关"+n.chapter);
                }
            }
        }
        if(out!=null) {
            boolean cleared=!result.available.isEmpty();
            out.setBoolean("cleared",cleared);
            Node base=cleared?result.base():nodes.get(0);
            out.setString("partnerKey",base.key);
            out.setString("era",base.label);
            StringBuilder forms=new StringBuilder();
            for(int i=1;i<result.available.size();i++) {
                if(i>1) forms.append("、");
                forms.append(result.available.get(i).label);
            }
            out.setString("forms",forms.toString());
            if(cleared && result.next!=null) {
                out.setInteger("nextMission",result.next.id);
                out.setString("nextUnlock",result.next.label);
            }
        }
        // A missing reference must not overwrite an existing partner's stats.
        if(out==null && (result.available.isEmpty() || !terms.hasBasis(result.rates))) return null;
        return result;
    }
}
