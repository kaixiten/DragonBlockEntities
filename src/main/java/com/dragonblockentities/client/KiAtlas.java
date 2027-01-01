package com.dragonblockentities.client;

import com.dragonblockentities.model.ModelAssets;
import com.dragonblockentities.roster.LookCatalog;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoCube;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoQuad;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoVertex;
import com.dragonblockentities.internal.gecko.util.MatrixStack;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import javax.vecmath.Matrix4f;
import javax.vecmath.Point3f;
import javax.vecmath.Vector3f;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;

/** Geometry-space ink. Only stock faces with a verified, single front quad have anchors. */
final class KiAtlas {
    static final class Look {
        final ResourceLocation skin;
        final float x, y, w, h, resting;
        final int tint;
        final int[] eye;
        final boolean fang;
        Look(String[] f) {
            skin=ModelAssets.skin(f[0]);
            float width=Integer.parseInt(f[5]), height=Integer.parseInt(f[6]);
            x=Integer.parseInt(f[1])/width;
            y=Integer.parseInt(f[2])/height;
            w=Integer.parseInt(f[3])/width;
            h=Integer.parseInt(f[4])/height;
            resting=Integer.parseInt(f[7])/height;
            tint=Integer.parseInt(f[9],16);
            // Outer corner, brow, inner corner and lower lid on the 128px public head.
            switch(f[0]) {
                case "goku": eye=new int[]{20,55,55,74,79}; break;
                case "vegeta": eye=new int[]{18,60,54,75,77}; break;
                case "piccolo": eye=new int[]{13,59,53,74,76}; break;
                case "broly": eye=new int[]{17,64,55,80,81}; break;
                default: eye=null;
            }
            fang="fang".equals(f[8]);
            if (!(x>=0 && y>=0 && w>0 && h>0 && x+w<=1 && y+h<=1 && resting>0 && resting<h))
                throw new IllegalArgumentException("Invalid face anchors for "+f[0]);
        }
    }

    private static final Map<String,Look> LOOKS = read();

    private static Map<String,Look> read() {
        Map<String,Look> map = new HashMap<>();
        InputStream stream = KiAtlas.class.getResourceAsStream("/assets/dragonblockentities/ki-faces.tsv");
        if (stream==null) throw new IllegalStateException("Missing public face anchors");
        try (BufferedReader in = new BufferedReader(new InputStreamReader(stream,StandardCharsets.UTF_8))) {
            String line;
            while ((line=in.readLine()) != null) {
                if (line.isEmpty() || line.startsWith("#")) continue;
                String[] f = line.split("\t",-1);
                if (f.length!=10 || LookCatalog.get(f[0])==null || map.put(f[0],new Look(f))!=null)
                    throw new IllegalArgumentException("Invalid DBE face entry "+f[0]);
            }
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read face anchors", e);
        }
        return map;
    }

    private final Point3f point=new Point3f();
    private final Vector3f normal=new Vector3f();
    private final Matrix4f pose=new Matrix4f();
    private GeoVertex a,b,d;
    private Look current;
    private float du,dv;

    void clear() { current=null; a=b=d=null; }

    boolean bind(String key,String model) {
        Look entry=LOOKS.get(key);
        if (entry==null || !key.equals(model) || ModelAssets.isHotSwap(key)
                || !Portrait.stock(ModelAssets.packagedGeometry(model)) || !Portrait.stock(entry.skin)) return false;
        current=entry;
        return true;
    }

    void capture(String name,int index,GeoCube cube,MatrixStack stack) {
        if (current==null || index!=0 || !"head".equals(name)) return;
        GeoQuad face=cube.quads[2];
        if (face==null || face.vertices.length!=4) return;
        GeoVertex[] vs=face.vertices;
        GeoVertex anchor=vs[0], right=vs[1], bottom=vs[3];
        if (anchor.textureU==right.textureU) { right=vs[3]; bottom=vs[1]; }
        du=right.textureU-anchor.textureU;
        dv=bottom.textureV-anchor.textureV;
        // A changed mesh can no longer guarantee the same mouth location.
        if (Math.abs(du)<1e-6f || Math.abs(dv)<1e-6f
                || current.x < Math.min(anchor.textureU,right.textureU)-1e-5f
                || current.x+current.w > Math.max(anchor.textureU,right.textureU)+1e-5f
                || current.y < Math.min(anchor.textureV,bottom.textureV)-1e-5f
                || current.y+current.h > Math.max(anchor.textureV,bottom.textureV)+1e-5f) return;
        a=anchor; b=right; d=bottom;
        pose.set(stack.getModelMatrix());
        normal.set(face.normal.getX(),face.normal.getY(),face.normal.getZ());
        stack.getNormalMatrix().transform(normal);
    }

    private void point(Tessellator t,float x,float y) {
        float u=(current.x+current.w*x-a.textureU)/du;
        float v=(current.y+current.h*y-a.textureV)/dv;
        point.set(a.position);
        point.x+=(b.position.x-a.position.x)*u+(d.position.x-a.position.x)*v;
        point.y+=(b.position.y-a.position.y)*u+(d.position.y-a.position.y)*v;
        point.z+=(b.position.z-a.position.z)*u+(d.position.z-a.position.z)*v;
        pose.transform(point);
        t.addVertex(point.x,point.y,point.z);
    }

    private void strip(Tessellator t,int rgb,float l,float r,float tl,float tr,float bl,float br) {
        t.setColorOpaque_I(rgb);
        point(t,l,tl);point(t,r,tr);point(t,r,br);point(t,l,bl);
    }

    private void lid(Tessellator t, float x, float y) {
        point(t,(Math.min(a.textureU,b.textureU)+Math.abs(du)*x/128f-current.x)/current.w,
                (Math.min(a.textureV,d.textureV)+Math.abs(dv)*y/128f-current.y)/current.h);
    }

    private void blink(Tessellator t,float amount) {
        int[] e=current.eye;
        if (e==null) return;
        for (int sign=1;sign>=-1;sign-=2) {
            int middle=sign>0 ? 0 : 128;
            int l=middle+sign*e[0], r=middle+sign*e[2];
            float edge=e[1]+(e[4]-e[1])*amount;
            float inner=e[3]+(e[4]-e[3])*amount;
            t.setColorOpaque_I(current.tint);
            lid(t,l,e[1]); lid(t,r,e[3]); lid(t,r,inner); lid(t,l+sign*3,edge);
            t.setColorOpaque_I(0x261822);
            lid(t,l+sign*3,edge-1); lid(t,r,inner-1); lid(t,r,inner+1); lid(t,l+sign*3,edge+1);
        }
    }

    void draw(ResourceLocation skin,int frame,float blink) {
        if (a==null || current==null || !current.skin.equals(skin) || frame<0 || frame>10 || (frame==0 && (blink<=0 || current.eye==null))) return;
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT|GL11.GL_POLYGON_BIT|GL11.GL_DEPTH_BUFFER_BIT|GL11.GL_CURRENT_BIT);
        try {
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            GL11.glDepthMask(false);
            GL11.glEnable(GL11.GL_POLYGON_OFFSET_FILL);
            GL11.glPolygonOffset(-1,-2);
            Tessellator t=Tessellator.instance;
            t.startDrawingQuads();
            t.setNormal(normal.x,normal.y,normal.z);
            if (blink>0) {
                blink(t,blink);
                t.draw();
                return;
            }
            float y=current.resting/current.h;
            float open=Math.max(0,frame-3)/7f;
            float width=.39f+frame*.009f;
            float top=y-.037f-.11f*open;
            float bottom=y+.05f+.34f*open;
            // Cover the resting ink in a narrow band only. Keep the chin, nose and cheek marks.
            strip(t,current.tint,.02f,.98f,y-.06f,y-.06f,y+.08f,y+.08f);
            for (int j=0;j<8;j++) {
                float l=j*.25f-1, r=l+.25f;
                float x0=.5f+l*width, x1=.5f+r*width;
                float t0=top+l*l*.06f, t1=top+r*r*.06f;
                float b0=bottom-l*l*(.025f+.21f*open), b1=bottom-r*r*(.025f+.21f*open);
                strip(t,0x1a1016,x0,x1,t0,t1,b0,b1);
                if (j==0 || j==7) continue;
                float tooth=current.fang && (j==1 || j==6) ? open*.05f : 0;
                strip(t,0xfff9e9,x0,x1,t0+.026f,t1+.026f,t0+.05f+open*.05f+tooth,t1+.05f+open*.05f+tooth);
                if (open>.23f) {
                    strip(t,0x621b23,x0,x1,t0+.054f+open*.05f+tooth,t1+.054f+open*.05f+tooth,b0-.036f,b1-.036f);
                    if (j>=2 && j<=5)
                        strip(t,0xc2666a,x0,x1,b0-.12f*open,b1-.12f*open,b0-.03f,b1-.03f);
                }
            }
            t.draw();
        } finally {
            GL11.glPopAttrib();
        }
    }
}
