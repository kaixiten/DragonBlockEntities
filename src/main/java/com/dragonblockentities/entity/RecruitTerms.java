package com.dragonblockentities.entity;

import JinRyuu.JRMCore.JRMCoreH;
import JinRyuu.JRMCore.JRMCoreMsn;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.nbt.NBTTagCompound;

/** Server quote, derived from the actual enemy in the owner's completed story. */
final class RecruitTerms {
    private static final int[] LIMITS={1000,10000,50000,250000,1000000,3000000};
    private static final int[] COST={0,500,2000,10000,50000,100000,250000,500000};
    private static final String TP="jrmcTpint";

    static final class Stats {
        final double hp,atk;
        final int tier,mission;
        final String reference;
        Stats(int id,long h,long a) {
            hp=h*0.8D;
            atk=a*0.8D;
            mission=id;
            reference="";
            int rank=1;
            for(long limit:LIMITS) if(h*a>=limit*limit) rank++;
            tier=rank;
        }

        // The source already represents a level-one partner. Never apply the
        // mission discount twice or inherit the source's allegiance/TP tier.
        Stats(double health,double attack,Basis basis) {
            hp=health*basis.percent/100D;
            atk=attack*basis.percent/100D;
            mission=basis.mission;
            reference=basis.label+" × "+basis.percent+"%";
            tier=0;
        }
    }

    static final class Rates {
        private Stats base;
        private Map<String,Stats> forms;
        private boolean evil,invalid;

        Stats form(String key) { return forms==null?null:forms.get(key); }
        Stats baseFor(String key) {
            Stats exact=form(key);
            return exact!=null?exact:base;
        }

        String check(NBTTagCompound saved,NBTTagCompound out,PartnerStory.Progress progress) {
            if(invalid) return "主线数值未匹配";
            if(!evil) return null;
            Stats first=baseFor(out.getString("partnerKey"));
            if(first==null) return "主线代价未匹配";
            int tier=first.tier;
            if(progress!=null) for(int i=1;i<progress.available.size();i++) {
                Stats form=form(progress.available.get(i).key);
                if(form!=null) tier=Math.max(tier,form.tier);
            }
            int align=saved.hasKey("jrmcAlign",99)?saved.getInteger("jrmcAlign"):-1;
            int balance=Math.max(0,saved.getInteger(TP));
            out.setInteger("tier",tier);
            out.setInteger("cost",COST[tier]);
            out.setInteger("alignment",align);
            out.setInteger("balance",balance);
            if(align<0 || align>100) return "未读取到善恶值";
            if(!JRMCoreH.Algnmnt_Evil(align)) return "仅恶阵营可招募";
            if(balance<COST[tier]) return "TP 不足";
            return null;
        }
    }

    private static final class Gate {
        final String title,target,form;
        final boolean evil;
        Gate(String title, String target) {
            this.title=title;
            this.target=target;
            this.form="*";
            this.evil=false;
        }
        Gate(String[] row) {
            title=row[2]; target=row[3]; form=row[4]; evil="EVIL".equals(row[5]);
        }
    }
    private final Map<Integer,List<Gate>> gates=new HashMap<>();
    private Basis basis;

    // These partners have no encounter of their own. Pin the source to a
    // specific battle or untransformed model, independent of later story unlocks.
    private static final class Basis {
        final int mission,percent;
        final String label,key;
        final Gate gate;
        final Basis partner;

        Basis(PartnerStory source,String[] row) throws IOException {
            // Requiring an already resolved definition prevents reference cycles.
            if("PARTNER".equals(row[2]) && (source.terms.basis==null || !"*".equals(row[3])))
                throw new IOException("Unknown partner basis for "+row[0]);
            partner="PARTNER".equals(row[2])?source.terms.basis:null;
            mission=partner!=null || "PROFILE".equals(row[2])?0:Integer.parseInt(row[2]);
            key=row[3];
            percent=Integer.parseInt(row[4]);
            label=row[5];
            if(percent<=0 || label.isEmpty()) throw new IOException("Invalid partner basis for "+row[0]);
            // A mission can supply stats even when its outfit is absent from this roster.
            // This reference never creates an extra unlock or a recruitment cost.
            if(row.length==8) {
                if (mission<=0 || !"*".equals(key) || row[6].isEmpty() || row[7].isEmpty() || "-".equals(row[7]))
                    throw new IOException("Invalid reference battle for "+row[0]);
                gate=new Gate(row[6],row[7]);
                return;
            }
            if(partner!=null) {
                gate=null;
                return;
            }
            if(mission==0) {
                PartnerStory.Node node=source.saved(key,-1);
                if(node==null || node.kind=='F') throw new IOException("Unknown base model "+key);
                gate=null;
                return;
            }
            List<Gate> candidates=source.terms.gates.get(mission);
            if(candidates!=null) for(Gate entry:candidates) {
                if(entry.form.equals(key) && !entry.target.equals("-")) {
                    gate=entry;
                    return;
                }
            }
            throw new IOException("Unknown source battle for "+row[0]);
        }

        Stats resolve(List<JRMCoreMsn> missions) {
            if(partner!=null) {
                Stats source=partner.resolve(missions);
                return source==null?null:new Stats(source.hp,source.atk,this);
            }
            if(gate==null) {
                MobProfile profile=MobProfiles.byName().get(key);
                return profile==null?null:new Stats(profile.maxHealth,profile.attackDamage,this);
            }
            if(missions==null) return null;
            for(JRMCoreMsn entry:missions) {
                if(entry==null || entry.getId()!=mission || entry.getSubtitle()==null ||
                        entry.getSubtitle().isEmpty() || !gate.title.equals(entry.getSubtitle().get(0))) continue;
                Stats source=readStats(entry,gate.target);
                return source==null?null:new Stats(source.hp,source.atk,this);
            }
            return null;
        }
    }

    boolean hasBasis(Rates rates) { return basis==null || rates.base!=null; }

    void resolveBasis(List<JRMCoreMsn> missions,Rates rates) {
        if(basis==null) return;
        rates.base=basis.resolve(missions);
        rates.invalid=rates.base==null;
    }

    static void load(Map<String,PartnerStory> people) throws IOException {
        InputStream stream=RecruitTerms.class.getResourceAsStream("/assets/dragonblockentities/recruit-terms.tsv");
        if(stream==null) throw new IOException("Missing DBE recruitment terms");
        try(BufferedReader in=new BufferedReader(new InputStreamReader(stream,StandardCharsets.UTF_8))) {
            String line;
            while((line=in.readLine())!=null) {
                if(line.isEmpty() || line.startsWith("#")) continue;
                String[] row=line.split("\t",-1);
                PartnerStory story=people.get(row[0]);
                if(row.length!=6 || story==null || !row[5].matches("ALLY|EVIL"))
                    throw new IOException("Invalid recruitment terms "+line);
                RecruitTerms terms=story.terms;
                int id=Integer.parseInt(row[1]);
                Gate gate=new Gate(row);
                if(terms.gates.isEmpty() && gate.evil &&
                        (id!=story.node(0).id || !gate.title.equals(story.node(0).title) || !gate.form.equals("*")))
                    throw new IOException("Missing initial enemy "+line);
                if(!gate.form.equals("*") && !gate.form.equals("-") && story.saved(gate.form,-1)==null)
                    throw new IOException("Unknown story form "+line);
                List<Gate> entries=terms.gates.computeIfAbsent(id,k->new ArrayList<>());
                for(Gate previous:entries) if(previous.evil!=gate.evil || previous.form.equals(gate.form))
                    throw new IOException("Conflicting terms "+line);
                entries.add(gate);
            }
        }
        InputStream bases=RecruitTerms.class.getResourceAsStream("/assets/dragonblockentities/recruit-bases.tsv");
        if(bases==null) throw new IOException("Missing DBE partner bases");
        try(BufferedReader in=new BufferedReader(new InputStreamReader(bases,StandardCharsets.UTF_8))) {
            String line;
            while((line=in.readLine())!=null) {
                if(line.isEmpty() || line.startsWith("#")) continue;
                String[] row=line.split("\t",-1);
                if((row.length!=6 && row.length!=8) || !people.containsKey(row[0]) || !people.containsKey(row[1]))
                    throw new IOException("Invalid partner basis "+line);
                RecruitTerms terms=people.get(row[0]).terms;
                if(terms.basis!=null || !terms.gates.isEmpty()) throw new IOException("Conflicting partner basis "+line);
                terms.basis=new Basis(people.get(row[1]),row);
            }
        }
    }

    // Called in live mission order. Multi-enemy battles must use the exact target,
    // never another fighter's numbers. "-" is an allegiance-only milestone.
    void visit(JRMCoreMsn mission,Rates rates) {
        if(gates.isEmpty()) return;
        List<Gate> entries=gates.get(mission.getId());
        if(entries==null) return;
        for(Gate gate:entries) if(gate.title.equals(mission.getSubtitle().get(0))) apply(mission,rates,gate);
    }
    private void apply(JRMCoreMsn mission,Rates rates,Gate gate) {
        rates.evil=gate.evil;
        if("-".equals(gate.target)) return;
        Stats stats=readStats(mission,gate.target);
        if(stats==null) {
            rates.invalid=true;
        } else if("*".equals(gate.form)) {
            rates.base=stats;
        } else {
            if(rates.forms==null) rates.forms=new HashMap<>();
            rates.forms.put(gate.form,stats);
        }
    }

    private static Stats readStats(JRMCoreMsn mission,String target) {
        if(mission.getObjectives()==null) return null;
        for(List<String> group:mission.getObjectives()) {
            if(group==null) continue;
            for(String obj:group) {
                if(obj==null || !(obj.startsWith("kill;") || obj.startsWith("killsame;"))) continue;
                String[] fields=obj.split(";");
                if(fields.length<2 || !fields[1].equals("N"+target)) continue;
                long hp=0,attack=0;
                try {
                    for(String field:fields) {
                        if(field.startsWith("H")) hp=Integer.parseInt(field.substring(1));
                        if(field.startsWith("A")) attack=Integer.parseInt(field.substring(1));
                    }
                } catch(NumberFormatException badStat) { return null; }
                if(hp<=0 || attack<=0) return null;
                return new Stats(mission.getId(),hp,attack);
            }
        }
        return null;
    }

    static boolean berserk(String key) {
        return "legacy_cellmax".equals(key) || "legacy_cellperfectmax".equals(key)
            || "kidbuu".equals(key) || "mix_ex_oozaru".equals(key) || "legacy_goldoozaru".equals(key);
    }

    // Include the warning in the confirmation so an old or stale screen can't
    // silently agree to a new hazard. Never take a price from the client.
    static int quote(NBTTagCompound out) {
        return out.getInteger("tier")+(out.getBoolean("berserk")?16:0);
    }

    static void charge(NBTTagCompound saved,NBTTagCompound out) {
        int cost=out.getInteger("cost");
        if(cost==0) return;
        int left=saved.getInteger(TP)-cost;
        saved.setInteger(TP,left);
        out.setInteger("balance",left);
    }
}
