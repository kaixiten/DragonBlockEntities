package com.dragonblockentities.client;

import com.dragonblockentities.entity.DbeMobEntity;
import com.dragonblockentities.entity.FighterForms;
import com.dragonblockentities.roster.LookCatalog;
import javax.vecmath.Matrix4f;
import javax.vecmath.Point3f;
import javax.vecmath.Vector3f;
import net.minecraft.client.Minecraft;
import net.minecraft.util.ResourceLocation;
import net.minecraft.client.renderer.Tessellator;
import org.lwjgl.opengl.GL11;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoCube;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoQuad;
import com.dragonblockentities.internal.gecko.util.MatrixStack;

/** A visual layer only. Health never switches melee sets, hitboxes or the registered entity. */
final class BattleWear {
    private static boolean custom(String key) {
        return com.dragonblockentities.model.ModelAssets.isHotSwap(key);
    }
    static int level(DbeMobEntity m) {
        return FighterForms.wear ? DbeMobEntity.injuryStage(m.getHealth(),m.getMaxHealth()) : 0;
    }
    static int clothing(DbeMobEntity m) {
        return FighterForms.wear ? Math.max(level(m),m.outfitWear()) : 0;
    }
    static LookCatalog.Look replacement(DbeMobEntity m) {
        // Most looks have no alternate geometry. Avoid querying texture
        // overrides repeatedly for those looks during a single render.
        int n=clothing(m);
        if (n<2) return null;
        String model=m.currentModelKey();
        String key;
        switch(model) {
            case "legacy_vegeta0": key="legacy_vegeta0damaged"; break;
            case "legacy_piccolo2": case "piccolo": key="legacy_piccoloinjury"; break;
            case "frieza":
                // The final form's alternate skin depicts a bodily injury.
                int wound=level(m);
                if (wound<2) return null;
                key=wound>=3?"legacy_freeza6damaged":"legacy_freeza5damaged"; break;
            default: return null;
        }
        if (!model.equals(m.currentTextureKey()) || custom(model)) return null;
        return LookCatalog.get(key);
    }
    static String model(DbeMobEntity m) {
        LookCatalog.Look look=replacement(m);
        return look==null ? m.currentModelKey() : look.key;
    }
    static String skin(DbeMobEntity m) {
        LookCatalog.Look look=replacement(m);
        return look==null ? m.currentTextureKey() : look.key;
    }

    // Adjacent atlas columns are front/back, or right/left. See BattleWearTexture.
    private static final int CHEEK=0, TORSO=1, BICEPS=2, WRIST=4, PLATE=6, GI=8, TUNIC=10, JACKET=12, NAMEK=14;
    private static final int ORANGE=16, PURPLE=18, BLUE=20, DENIM=22, WHITE=24, NAMEK_LEG=26;
    private static final int BLUE_SLEEVE=28, DENIM_SLEEVE=30;
    private enum Rig {
        STANDARD, GIANT, HIRU_FULL, HIRU_UPPER, HIRU_LOWER;

        static Rig forSkin(LookCatalog.Look look) {
            // All four share the same geometry. The missing half is transparent
            // in the skin, so GeckoLib's bone visibility alone cannot filter it.
            switch(look.key) {
                case "dmz_saga_hirudegarn_incomplete1": return HIRU_UPPER;
                case "dmz_saga_hirudegarn_incomplete2": return HIRU_LOWER;
                case "dmz_saga_hirudegarn":
                case "dmz_saga_super_hirudegarn": return HIRU_FULL;
                default: return look.giant() ? GIANT : STANDARD;
            }
        }
    }

    private Rig rig;
    private int injury, outfit, chest, sleeve, leg, occupied, count;
    // Head, chest, eight limb segments and the two halves of the abdomen.
    private final Surface[] surfaces=new Surface[1 + 2 + 8*4 + 2*2];

    void begin(DbeMobEntity m) {
        count=occupied=0;
        injury=level(m);
        outfit=FighterForms.wear ? Math.max(injury,m.outfitWear()) : 0;
        if(outfit==0) return;
        LookCatalog.Look look=LookCatalog.get(m.currentTextureKey());
        if(look==null || m.isInvisible() || custom(m.currentModelKey())) {
            outfit=0;
            return;
        }
        String name=look.label, key=look.key;
        rig=Rig.forSkin(look);
        // Never expose human skin under an alien carapace or on an unrecognised uniform.
        chest=TORSO;
        sleeve=leg=BICEPS;
        if(rig!=Rig.STANDARD) {
            // Neutral impact marks on fur, carapace and non-human skin. Only
            // expose a coloured underlayer when the outfit actually matches.
            if("dmz_saga_ozaruvegeta".equals(key)) {
                chest=PLATE;
            } else if("dmz_saga_majunia_giant".equals(key)) {
                chest=NAMEK;
                leg=NAMEK_LEG;
            }
        } else if(name.startsWith("比克")) {
            leg=NAMEK_LEG;
            // The damaged variant already has an open chest and the cape covers the clean one.
            if(!"piccolo".equals(key) && replacement(m)==null && !name.contains("战损")) chest=NAMEK;
        } else if(name.startsWith("布罗利")) {
            leg=name.contains("龙珠超")?PURPLE:WHITE;
            if(name.contains("战甲")) chest=PLATE;
        } else if(name.startsWith("贝吉塔（") || name.startsWith("悟空（战斗服") ||
                name.startsWith("孙悟饭（少年·战斗服")) {
            leg=BLUE;
            if(name.contains("布欧篇") || name.contains("魔人") || name.contains("红衣")) chest=TUNIC;
            else if(!name.contains("超四") && !name.contains("巨猿") && !name.contains("战损")) {
                chest=PLATE;
                sleeve=BLUE_SLEEVE;
            }
        } else if(name.startsWith("特兰克斯")) {
            leg=DENIM;
            if(name.contains("夹克")) { chest=JACKET; sleeve=DENIM_SLEEVE; }
            else if(name.contains("战斗服")) { chest=PLATE; leg=BLUE; sleeve=BLUE_SLEEVE; }
        } else if(name.startsWith("孙悟饭") && (name.contains("紫衣") || name.contains("野兽"))) {
            chest=TUNIC;
            leg=PURPLE;
        } else if(name.startsWith("悟空（") || name.startsWith("孙悟天") || name.startsWith("克林")
                || name.startsWith("雅木茶") || name.startsWith("孙悟饭") && name.contains("橙衣")) {
            leg=ORANGE;
            if(!"goku_ui".equals(key) && !name.contains("超四") && !name.contains("战损") && !name.contains("赤膊"))
                chest=GI;
        }
    }

    void capture(String name,int cubeIndex,GeoCube cube,MatrixStack stack, TorsoSeams seams) {
        if(outfit==0 || cube.size.x<2 || cube.size.y<2 || cube.size.z<2) return;
        int part, tile;
        switch(name) {
            case "Head1": // Aniraza
                if(rig!=Rig.GIANT) return;
                part=0; tile=CHEEK; break;
            case "head": part=0; tile=CHEEK; break;
            case "body": part=1; tile=chest; break;
            case "right_arm": part=2; tile=sleeve; break;
            case "left_arm": part=3; tile=sleeve+1; break;
            case "right_leg": part=4; tile=leg; break;
            case "left_leg": part=5; tile=leg+1; break;
            case "right_forearm": part=6; tile=sleeve==BICEPS ? WRIST : -1; break;
            case "left_forearm": part=7; tile=sleeve==BICEPS ? WRIST+1 : -1; break;
            case "right_knee": case "right_underleg":
                if(rig==Rig.STANDARD) return;
                part=8; tile=WRIST+1; break;
            case "left_knee": case "left_underleg":
                if(rig==Rig.STANDARD) return;
                part=9; tile=WRIST; break;
            case "waist":
                if(rig==Rig.STANDARD || rig==Rig.GIANT || cubeIndex>1) return;
                // Hirudegarn: lower abdomen below the split, ribs above it.
                part=10+cubeIndex; tile=cubeIndex==0 ? TORSO : BICEPS+1; break;
            default: return;
        }
        if(rig==Rig.HIRU_UPPER || rig==Rig.HIRU_LOWER || rig==Rig.HIRU_FULL) {
            boolean lower=part==4 || part==5 || part==8 || part==9 || part==10;
            if((rig==Rig.HIRU_UPPER && lower) || (rig==Rig.HIRU_LOWER && !lower)) return;
            // Cube zero is the short hip joint. Put the marks down the thigh.
            if((part==4 || part==5) && cubeIndex!=1) return;
        }
        if(tile<0 || (occupied & (1<<part))!=0 || cube.quads[2]==null) return;
        // Tiles 0..5 are bruises on skin. All remaining atlas columns
        // describe cloth tears or fractured plates, including side faces.
        int stage = tile>=PLATE ? outfit : injury;
        if(stage==0) return;
        occupied|=1<<part;
        add(cube.quads[2],stack,seams,tile,false);
        if(part==0) return;
        int back=part==1 && tile!=TORSO ? tile+1 : tile;
        add(cube.quads[3],stack,seams,back,true);
        if(stage<2 || part==1 || part>=10) return;
        // On narrow side faces use the less busy of the pair.
        add(cube.quads[0],stack,seams,tile|1,false);
        add(cube.quads[1],stack,seams,tile|1,true);
    }
    private void add(GeoQuad face,MatrixStack stack,TorsoSeams seams,int tile,boolean flip) {
        if(face==null) return;
        if(surfaces[count]==null) surfaces[count]=new Surface();
        surfaces[count++].capture(face,stack,seams,tile,flip);
    }

    void draw(ResourceLocation skin) {
        if(count==0) return;
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT|GL11.GL_POLYGON_BIT|GL11.GL_COLOR_BUFFER_BIT);
        try {
            GL11.glEnable(GL11.GL_ALPHA_TEST);
            GL11.glAlphaFunc(GL11.GL_GREATER,.1F);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA,GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL11.glEnable(GL11.GL_POLYGON_OFFSET_FILL);
            GL11.glPolygonOffset(-2,-4);
            Minecraft.getMinecraft().getTextureManager().bindTexture(BattleWearTexture.get());
            Tessellator t=Tessellator.instance;
            t.startDrawingQuads();
            for(int i=0;i<count;i++) {
                Surface face=surfaces[i];
                face.draw(t,face.tile>=PLATE ? outfit : injury);
            }
            t.draw();
        } finally {
            Minecraft.getMinecraft().getTextureManager().bindTexture(skin);
            GL11.glPopAttrib();
        }
    }

    private static final class Surface {
        private final Point3f[] corners={new Point3f(),new Point3f(),new Point3f(),new Point3f()};
        private final Vector3f normal=new Vector3f();
        int tile;
        boolean flip;
        void capture(GeoQuad face,MatrixStack stack,TorsoSeams seams,int tile,boolean flip) {
            this.tile=tile;
            this.flip=flip;
            normal.set(face.normal.getX(),face.normal.getY(),face.normal.getZ());
            stack.getNormalMatrix().transform(normal);
            Matrix4f m=stack.getModelMatrix();
            for(int i=0;i<4;i++) {
                Point3f dst=corners[i];
                Vector3f src=face.vertices[i].position;
                if(seams!=null) seams.transform(dst,src,m);
                else { dst.set(src); m.transform(dst); }
            }
        }
        void draw(Tessellator t,int stage) {
            int u=tile%16, v=4*(tile/16)+stage-1;
            t.setNormal(normal.x,normal.y,normal.z);
            // Keep original vertex order even with mirrored or rotated skin UVs.
            for(int i=0;i<4;i++) {
                Point3f p=corners[i];
                boolean right=(i==0 || i==3) ^ flip;
                t.addVertexWithUV(p.x,p.y,p.z,(u+(right?.998:.002))/16,(v+(i<2?.002:.998))/8);
            }
        }
    }
}
