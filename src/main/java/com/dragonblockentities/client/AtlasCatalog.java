package com.dragonblockentities.client;

import com.dragonblockentities.roster.LookCatalog;
import com.dragonblockentities.DbeText;
import java.text.Normalizer;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Display facets live here so they never change team, AI, or race calculations in combat. */
public final class AtlasCatalog {
    static final String[][] FILTERS={
        {"全部篇章","龙珠","赛亚人篇","那美克星篇","沙鲁篇","布欧篇","龙珠超","GT","大魔","剧场版","其他篇章","龙珠Z"},
        {"全部宇宙","第1宇宙","第2宇宙","第3宇宙","第4宇宙","第5宇宙","第6宇宙","第7宇宙","第8宇宙","第9宇宙","第10宇宙","第11宇宙","第12宇宙","未分类"},
        {"全部种族","赛亚人","混血赛亚人","地球人","那美克星人","冰冻恶魔","人造人","魔人","神族","天使","其他种族"}
    };
    static final String[] UNIVERSES={"","伊旺 阿瓦莫","海勒斯 萨瓦 里布里安 萝吉 卡昆莎 吉西米",
        "莫斯可 堪培利 帕帕罗尼 阿尼拉扎 纳里拉马 卡多贝斯勒","奎特拉 柯尼克 嘎诺斯 达可利","亚拉克 库卡特尔",
        "象帕 芭朵斯 希特 加贝 卡莉芙拉 开尔 开芙拉 弗罗斯特 波塔莫 霹雳纳 萨欧内尔","",
        "利吉尔 科伦","西打拉 莫吉托 贝尔盖莫 巴兹尔 拉凡达","朗姆西 克丝 扎马斯 黑悟空",
        "味美得 玛卡丽塔 吉连 托破 蒂斯破 昆西 卡塞拉尔 可可特 佐伊雷 塔巴","金 马蒂努"};
    private static boolean has(String names,String s) { return (" "+names+" ").contains(" "+s+" "); }
    static final Map<String,AtlasCatalog> ALL=new LinkedHashMap<>();
    static final Map<String,List<String>> GROUPS=new LinkedHashMap<>();

    private static String nameOf(String id) { return DbeText.fighterName(LookCatalog.get(id).fighterId); }

    // Registration order is also used outside the GUI. Keep this index strictly client-side.
    static {
        Map<String,String> sections=new LinkedHashMap<>();
        Map<String,List<String>> byName=new LinkedHashMap<>();
        Map<String,Integer> counts=new HashMap<>(), numbers=new HashMap<>();
        for(String id:LookCatalog.keys()) {
            String label=LookCatalog.get(id).label;
            byName.computeIfAbsent(nameOf(id),k->new ArrayList<>()).add(id);
            counts.merge(label,1,Integer::sum);
        }
        Map<String,List<String>> order=new LinkedHashMap<>();
        try(InputStream in=AtlasCatalog.class.getResourceAsStream("/assets/dragonblockentities/catalog-order.txt")) {
            if(in!=null) {
                BufferedReader reader=new BufferedReader(new InputStreamReader(in,StandardCharsets.UTF_8));
                String line,section="其他";
                while((line=reader.readLine())!=null) {
                    line=line.trim();
                    if(line.isEmpty()||line.startsWith("#"))continue;
                    if(line.startsWith("[")&&line.endsWith("]")) {
                        section=line.substring(1,line.length()-1);
                        continue;
                    }
                    int tab=line.indexOf('\t'); // Some character names contain spaces.
                    if(tab<1)continue;
                    String character=line.substring(0,tab);
                    List<String> remaining=byName.get(character);
                    if(remaining==null)continue;
                    sections.put(character,section);
                    List<String> ids=order.computeIfAbsent(character,k->new ArrayList<>());
                    for(String id:line.substring(tab+1).split("\\s+"))if(remaining.remove(id))ids.add(id);
                }
            }
        } catch(IOException e) {
            // An unreadable list must never hide an installed appearance.
            System.err.println("[DBE] Cannot read catalog order: "+e);
        }
        byName.forEach((name,rest)->order.computeIfAbsent(name,k->new ArrayList<>()).addAll(rest));
        order.forEach((name,ids)->{
            GROUPS.put(name,Collections.unmodifiableList(ids));
            for(String id:ids) {
                String label=LookCatalog.get(id).label;
                int number=counts.get(label)>1?numbers.merge(label,1,Integer::sum):0;
                ALL.put(id,new AtlasCatalog(id,sections.getOrDefault(name,"其他"),number));
            }
        });
    }

    final String key,name,label,search,detail,section,alias;
    private String localSearch;
    private int searchRevision=-1;
    final int saga,universe,race;
    private AtlasCatalog(String key,String section,int number) {
        this.key=key;
        this.section=section;
        label=LookCatalog.get(key).label;
        name=nameOf(key);
        // Some legacy fonts stop at a full-width parenthesis. Draw the qualifier independently.
        String suffix=(label.startsWith(name) ? label.substring(name.length()) : label).replaceFirst(" · [^ ]+\\.zip$","")
                .replace("（","").replace("）","").replace("·"," ").trim().replaceAll(" +"," ");
        detail=number==0?suffix:suffix+" 款"+number;
        race=race();
        int u=0;
        for(int i=1;i<=12;i++) if(has(UNIVERSES[i],name)) { u=i; break; }
        saga=saga(u);
        if(u==0 && (race<8 || saga!=10 || has("比鲁斯 维斯 比克大魔王 界王神辛 老界王神 杰比特 地球天神 波波先生",name))) u=7;
        universe=u==0?13:u;
        alias="悟空".equals(name)?"孙悟空":name.startsWith("孙")?name.substring(1):"";
        search=normalize(name+detail)+" "+normalize(alias+detail)+" "+key.toLowerCase(Locale.ROOT)+" "+
                normalize(section)+" "+normalize(FILTERS[0][saga])+" "+normalize(FILTERS[1][universe])+" "+normalize(FILTERS[2][race]);
    }
    private static String normalize(String input) {
        return fold(input).replaceAll("[（）()·\\s　]+","");
    }
    private static String fold(String input) {
        return Normalizer.normalize(input.toLowerCase(Locale.ROOT),Normalizer.Form.NFD)
                .replaceAll("\\p{M}+","");
    }
    // Only build this on a non-empty query. F3+T and language changes both
    // invalidate the index without changing any stored group or appearance IDs.
    private String localizedSearch() {
        if(searchRevision!=AtlasText.revision()) {
            localSearch=normalize(DbeText.look(key))+" "+normalize(DbeText.text(name)+AtlasText.translated(detail))+" "+
                    normalize(DbeText.text(section))+" "+normalize(DbeText.text(FILTERS[0][saga]))+" "+
                    normalize(DbeText.text(FILTERS[1][universe]))+" "+normalize(DbeText.text(FILTERS[2][race]));
            searchRevision=AtlasText.revision();
        }
        return localSearch;
    }
    boolean matchFilters(int[] filters) {
        return filters==null || ((filters[0]==0 || filters[0]==saga) && (filters[1]==0 || filters[1]==universe)
                && (filters[2]==0 || filters[2]==race));
    }
    private boolean match(String[] terms,int[] filters) {
        if(!matchFilters(filters))return false;
        for(String term:terms) {
            if(search.contains(term) || localizedSearch().contains(term))continue;
            int prefix=term.startsWith(name)?name.length():term.startsWith(alias)?alias.length():0;
            if(prefix==0 || !search.contains(term.substring(prefix)))return false;
        }
        return true;
    }

    /** A folder has no selectable model of its own. Only leaves are passed to the NPC editor. */
    public static final class Row {
        public final String name, key;
        final AtlasCatalog entry;
        final int count;
        private Row(AtlasCatalog entry,int count) {
            this.entry=entry;
            this.name=entry.name;
            this.count=count;
            this.key=count>1?null:entry.key;
        }
        public boolean folder() {return key==null;}
        /** Stable first appearance even for a collapsed character row. */
        public String initialKey() {return entry.key;}
        public String caption(boolean inside) {
            if(folder())return DbeText.text(name)+"  ("+count+") >";
            if(inside)return entry.detail.isEmpty()?DbeText.tr("dbe.ui.standard"):AtlasText.translated(entry.detail);
            return editorTitle(key);
        }
        public boolean contains(String id) {
            if(!folder())return key.equals(id);
            AtlasCatalog look=ALL.get(id);
            return look!=null && name.equals(look.name);
        }
        private int rank(String term) {
            if(entry.key.equalsIgnoreCase(term))return 0;
            if(name.equalsIgnoreCase(term) || entry.alias.equals(term)
                    || fold(DbeText.text(name)).equals(term))return 1;
            return name.startsWith(term) || fold(DbeText.text(name)).startsWith(term)?2:3;
        }
    }
    public static List<Row> browse(String query,String folder) {
        return browse(query,folder,null,null,false,folder==null && query.trim().isEmpty());
    }
    // The atlas selects a real look immediately. Keep the NPC+ folder/leaf API separate.
    static List<Row> characters(String query,int[] filters,List<String> subset,boolean recent) {
        Map<String,Row> first=new LinkedHashMap<>();
        for(Row row:browse(query,null,filters,subset,recent,false))
            first.putIfAbsent(row.name,row);
        return new ArrayList<>(first.values());
    }
    // Legacy fonts in NPC+ can stop at a full-width bracket. Keep the variant visible.
    public static String editorTitle(String id) {
        String title=modelTitle(id);
        return title==null?null:title.replace("（"," - ").replace("）","");
    }
    public static String modelTitle(String id) {
        AtlasCatalog look=ALL.get(id);
        return look==null?null:DbeText.look(id);
    }
    /** Keep the form visible in the NPC+ title when the outfit won't fit.
     * Use the same source qualifiers as the atlas, never parse translated punctuation. */
    public static String modelTitleWithoutOutfit(String id) {
        AtlasCatalog look=ALL.get(id);
        if(look==null) return null;
        int start=look.label.lastIndexOf('·'), end=look.label.lastIndexOf('）');
        if(start<0 || end<=start+1) return modelTitle(id);
        String form=look.label.substring(start+1,end).trim();
        return DbeText.text(look.name)+" "+AtlasText.translated(form);
    }
    private static List<Row> browse(String query,String folder,int[] filters,List<String> subset,boolean recent,boolean grouped) {
        String q=fold(query.trim());
        String[] terms=q.split("[\\s　（）()·]+");
        List<Row> result=new ArrayList<>();
        if(recent) {
            for(String id:subset) {
                AtlasCatalog look=ALL.get(id);
                if(look!=null && look.match(terms,filters))result.add(new Row(look,1));
            }
            return result;
        }
        for(Map.Entry<String,List<String>> family:GROUPS.entrySet()) {
            if(folder!=null && !folder.equals(family.getKey()))continue;
            int count=0;
            AtlasCatalog first=null;
            for(String id:family.getValue()) {
                AtlasCatalog look=ALL.get(id);
                if((subset!=null && !subset.contains(id)) || !look.match(terms,filters))continue;
                if(!grouped)result.add(new Row(look,1));
                if(count++==0)first=look;
            }
            if(grouped && count>0)result.add(new Row(first,count));
        }
        // Stable sorting keeps variants in the same order as the arrow controls.
        if(!q.isEmpty() && terms.length>0)result.sort(Comparator.comparingInt(row->row.rank(terms[0])));
        return result;
    }
    private int race() {
        if(has("悟空 贝吉塔 布罗利 巴达克 悟吉塔 贝吉特 拉蒂兹 那巴 帕拉伽斯 达列斯 加贝 卡莉芙拉 开尔 开芙拉 赛亚人战士 堪巴 黑悟空",name))return 1;
        if(has("孙悟饭 孙悟天 特兰克斯 悟天克斯 小芳 黑悟饭",name))return 2;
        if(has("克林 雅木茶 天津饭 琪琪 布尔玛 龟仙人 比迪丽 撒旦先生 饺子 弥次郎兵卫 紫军曹 布鲁将军 怀特将军 紫罗兰上校 占卜婆婆 兰琪 桃白白 鹤仙人 悟饭爷爷 欧布 小舞 斯波比奇 乌帕 勃拉 那木 柴巴王 布拉克副官",name))return 3;
        if(has("比克 比克大魔王 那美克星人 那美克星战士 内鲁 史拉格 地球天神 霹雳纳 萨欧内尔",name))return 4;
        if(has("弗利萨 古拉 库尔德王 齐尔德 弗罗斯特",name))return 5;
        if(name.matches(".*(人造人|机器人|沙鲁|伽马|球神).*|超级17号|阿诺中尉|格罗博士|阿尼拉扎"))return 6;
        if(name.startsWith("魔人")&&!name.equals("魔人士兵"))return 7;
        if(has("比鲁斯 象帕 伊旺 海勒斯 莫斯可 奎特拉 亚拉克 利吉尔 西打拉 朗姆西 味美得 金 扎马斯 杰比特 界王神辛 老界王神",name))return 8;
        if(has("阿瓦莫 萨瓦 堪培利 柯尼克 库卡特尔 芭朵斯 维斯 科伦 莫吉托 克丝 玛卡丽塔 马蒂努",name))return 9;
        return 10;
    }
    private int saga(int u) {
        if(label.matches(".*(大魔|迷你).*")||name.matches("球神.*|格罗里奥|戈麻.*|魔人杜乌|魔人库乌|美达玛加"))return 8;
        if(label.contains("GT")||name.matches(".*星龙|贝比|超级17号|利尔德|路德|巴拉三兄弟"))return 7;
        if(label.contains("赛亚人篇")||has("那巴 拉蒂兹 栽培人",name))return 2;
        if(label.contains("布欧篇")||has("魔人布欧 达普拉 普依 也戈 斯波比奇 老界王神 界王神辛 杰比特 悟天克斯",name))return 5;
        if(label.matches(".*(超蓝|超赛神|自在|野兽|橙色·巨大|黄金|黑金|宇宙生存|力之大会|未来篇).*")
                || u!=0 || has("比鲁斯 维斯 佳斯 格兰诺拉 魔罗 伽马1号 伽马2号 沙鲁 MAX 茨莱 雷莫 莫纳卡",name))return 6;
        if(label.contains("那美克")||has("弗利萨 古杜 多多利亚 丘夷 萨博 基纽 巴特 吉斯 利库姆 内鲁 那美克星战士",name))return 3;
        if(label.contains("沙鲁篇")||label.contains("人造人篇")||name.matches("人造人1[6-9]号|沙鲁|小沙鲁|格罗博士|库尔德王"))return 4;
        if(label.matches(".*(幼年|少年篇|武道会|红缎带).*")||name.matches(".*上校|.*军曹|皮拉夫.*|比克大魔王|阿诺中尉|大鼓|铜钹|铃鼓|怀特将军|蓝将军|布鲁将军|桃白白|鹤仙人|瑞特统帅|悟饭爷爷|占卜婆婆|乌帕|勃拉|熊贼|男狼|基朗|那木|兰琪|红缎带军机甲"))return 1;
        if(label.contains("Z 中期") || label.contains("Z 早期") || label.contains("Z 后期"))return 11;
        if(has("古拉 波杰克 布罗利 帕拉伽斯 赞佳 史拉格 邪念波 威洛博士 希尔德刚 达列斯 卡里克二世 人造人13号 人造人14号 人造人15号 沙维扎 生化布罗利",name))return 9;
        return 10;
    }
}
