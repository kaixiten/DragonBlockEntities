package com.dragonblockentities.client;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The book has two selectors. Periods belong to one character and each owns its looks. */
final class AtlasPeriods {
    static final class Period {
        final String title;
        final List<String> looks;
        Period(String title,List<String> looks) {
            this.title=title;
            this.looks=looks;
        }
    }

    private static final Map<String,List<Period>> INDEX=new HashMap<>();
    static {
        Map<String,Set<String>> remaining=new HashMap<>();
        AtlasCatalog.GROUPS.forEach((name,ids)->remaining.put(name,new LinkedHashSet<>(ids)));
        try(InputStream in=AtlasPeriods.class.getResourceAsStream("/assets/dragonblockentities/atlas-periods.txt")) {
            if(in!=null) {
                BufferedReader reader=new BufferedReader(new InputStreamReader(in,StandardCharsets.UTF_8));
                String line;
                while((line=reader.readLine())!=null) {
                    if(line.isEmpty() || line.startsWith("#"))continue;
                    String[] cols=line.split("\\t",3);
                    if(cols.length!=3 || !remaining.containsKey(cols[0]))continue;
                    List<String> ids=new ArrayList<>();
                    for(String id:cols[2].trim().split("\\s+"))
                        if(remaining.get(cols[0]).remove(id))ids.add(id);
                    if(!ids.isEmpty())INDEX.computeIfAbsent(cols[0],n->new ArrayList<>()).add(new Period(cols[1],ids));
                }
            }
        } catch(IOException e) {
            System.err.println("[DBE] Cannot read atlas periods: "+e);
        }
        // A new model or an incomplete data file must never make a look unreachable.
        remaining.forEach((name,ids)->{
            if(ids.isEmpty())return;
            List<Period> periods=INDEX.computeIfAbsent(name,n->new ArrayList<>());
            periods.add(new Period(periods.isEmpty()?"":"其他",new ArrayList<>(ids)));
        });
    }

    static List<Period> available(String key,int[] filters,List<String> favorites) {
        List<Period> all=INDEX.get(AtlasCatalog.ALL.get(key).name);
        if(favorites==null && filters[0]+filters[1]+filters[2]==0)return all;
        List<Period> result=new ArrayList<>();
        for(Period period:all) {
            List<String> ids=new ArrayList<>();
            for(String id:period.looks)
                if(AtlasCatalog.ALL.get(id).matchFilters(filters) && (favorites==null || favorites.contains(id)))ids.add(id);
            if(!ids.isEmpty())result.add(new Period(period.title,ids));
        }
        return result;
    }

    private final List<Period> periods;
    private int current;

    AtlasPeriods(String key,int[] filters,List<String> favorites) {
        List<Period> available=available(key,filters,favorites);
        for(int i=0;i<available.size();i++) {
            if(available.get(i).looks.contains(key)) {
                periods=available;
                current=i;
                return;
            }
        }
        // Empty tabs retain the previous preview, with no controls for unavailable looks.
        periods=Collections.singletonList(new Period("",Collections.singletonList(key)));
    }

    Period period(){return periods.get(current);}
    boolean multiple(){return periods.size()>1;}
    boolean hasLooks(){return period().looks.size()>1;}
    int number(){return current+1;}
    int size(){return periods.size();}

    String step(String key,int direction,boolean withinPeriod) {
        if(multiple() && !withinPeriod)
            return periods.get(Math.floorMod(current+direction,size())).looks.get(0);
        List<String> looks=period().looks;
        return looks.get(Math.floorMod(looks.indexOf(key)+direction,looks.size()));
    }
}
