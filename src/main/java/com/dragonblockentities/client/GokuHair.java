package com.dragonblockentities.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import javax.vecmath.Matrix3f;
import javax.vecmath.Matrix4f;
import javax.vecmath.Point3f;
import javax.vecmath.Vector3f;

import com.dragonblockentities.entity.DbeMobEntity;
import com.dragonblockentities.model.ModelAssets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoBone;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoCube;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoModel;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoQuad;
import com.dragonblockentities.internal.gecko.geo.render.built.GeoVertex;
import com.dragonblockentities.internal.gecko.resource.GeckoLibCache;
import com.dragonblockentities.internal.gecko.util.MatrixStack;

/** Deform the authored locks in head space. Never modify a cached bone or the actor's size. */
final class GokuHair {
    private static final Map<String,Mesh> meshes=new HashMap<>();

    private static final class Vertex {
        final float x,y,z,u,v,reach;
        final Vector3f normal;
        Vertex(GeoVertex vtx,MatrixStack stack,Vector3f n) {
            Point3f p=new Point3f(vtx.position);
            stack.getModelMatrix().transform(p);
            x=p.x*16;
            y=p.y*16-29;
            z=p.z*16;
            u=vtx.textureU;
            v=vtx.textureV;
            normal=n;
            reach=Math.min(1,Math.max(0,((float)Math.sqrt(x*x+y*y+z*z)-3)*.16F));
        }
    }

    private static final class Mesh {
        final GeoModel model;
        final GeoBone hair;
        final ResourceLocation skin;
        final boolean base,longHair,loose,spiked;
        final Vertex[] locks;
        Mesh(String key,GeoModel model,GeoBone hair) {
            this.model=model;
            this.hair=hair;
            skin=ModelAssets.skin(key);
            base="goku".equals(key);
            longHair="goku_ssj3".equals(key);
            spiked="goku_ssj".equals(key)||"goku_ssj2".equals(key)||"goku_blue".equals(key);
            loose=!longHair && !spiked;
            ArrayList<Vertex> out=new ArrayList<>();
            bake(hair,new MatrixStack(),out);
            locks=out.toArray(new Vertex[0]);
        }

        private void bake(GeoBone bone,MatrixStack s,ArrayList<Vertex> out) {
            s.push();
            s.translate(bone);
            s.moveToPivot(bone);
            s.rotate(bone);
            s.scale(bone);
            s.moveBackFromPivot(bone);
            for(GeoCube c:bone.childCubes) {
                s.push();
                s.moveToPivot(c);
                s.rotate(c);
                s.moveBackFromPivot(c);
                for(GeoQuad q:c.quads) {
                    if(q==null) continue;
                    Vector3f n=new Vector3f(q.normal.getX(),q.normal.getY(),q.normal.getZ());
                    s.getNormalMatrix().transform(n);
                    for(GeoVertex v:q.vertices) out.add(new Vertex(v,s,n));
                }
                s.pop();
            }
            for(GeoBone child:bone.childBones) bake(child,s,out);
            s.pop();
        }
    }

    private static Mesh mesh(String key,GeoModel model) {
        if(model==null) return null;
        Mesh old=meshes.get(key);
        if(old!=null && old.model==model) return old;
        GeoBone head=model.getBone("head").orElse(null);
        if(head==null || head.childBones.size()!=1 || head.childCubes.size()!=1) return null;
        GeoBone root=head.childBones.get(0);
        // The selected roster inserts bipedHead; the original blue rig
        // attaches its spikes directly to the head.
        if("bipedHead".equals(root.name) && root.childBones.size()==1) root=root.childBones.get(0);
        if(!root.name.startsWith("goku")) return null;
        Mesh next=new Mesh(key,model,root);
        meshes.put(key,next);
        return next;
    }

    private Mesh from,to;
    private float phase;
    private boolean captured;
    private final Matrix4f head=new Matrix4f();
    private final Matrix3f normals=new Matrix3f();
    private final Point3f point=new Point3f();
    private final Vector3f normal=new Vector3f();

    void prepare(GeoModel model,DbeMobEntity mob,GokuTransform motion) {
        captured=false;
        from=to=null;
        if(motion==null || motion.phase<=.02F || motion.phase>=1.30F || mob.isInvisible()) return;
        String key=mob.currentModelKey(),target=motion.hairTarget;
        if(target==null || !key.equals(mob.currentTextureKey())) return;
        ResourceLocation loc=ModelAssets.geoLocation(target);
        if("custom".equals(loc.getResourceDomain())) return;
        Mesh a=mesh(key,model),b=mesh(target,GeckoLibCache.getInstance().model(loc));
        if(a==null || b==null
                || a.locks.length==0 || b.locks.length==0
                || !Portrait.stock(a.skin) || !Portrait.stock(b.skin)
                || !Portrait.stock(loc) || !Portrait.stock(ModelAssets.geoLocation(key))) return;
        from=a;
        to=b;
        phase=motion.phase;
    }

    // The parent is the animated head. Capture it before entering the hair subtree.
    boolean capture(GeoBone bone,MatrixStack stack) {
        if(from==null || bone!=from.hair || bone.isHidden()) return false;
        head.set(stack.getModelMatrix());
        normals.set(stack.getNormalMatrix());
        captured=true;
        return true;
    }

    private static float ramp(float v,float a,float b) {
        return CharacterActing.smooth((v-a)/(b-a));
    }

    void draw(ResourceLocation skin,float red,float green,float blue,float alpha) {
        if(!captured) return;
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT|GL11.GL_COLOR_BUFFER_BIT|GL11.GL_DEPTH_BUFFER_BIT|GL11.GL_POLYGON_BIT);
        try {
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA,GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL11.glEnable(GL11.GL_DEPTH_TEST);
            GL11.glDepthMask(true);
            GL11.glDepthFunc(GL11.GL_LEQUAL);
            // Both material passes share exactly the same opaque geometry.
            // The depth test prevents seeing the back of a lock through its front.
            pass(from,false,red,green,blue,alpha);
            if(from!=to && phase>.18F) {
                GL11.glDepthMask(false);
                GL11.glDepthFunc(GL11.GL_EQUAL);
                pass(to,true,red,green,blue,alpha);
            }
        } finally {
            GL11.glPopAttrib();
            Minecraft.getMinecraft().getTextureManager().bindTexture(skin);
        }
    }

    private void pass(Mesh material,boolean color,float r,float g,float b,float alpha) {
        Minecraft.getMinecraft().getTextureManager().bindTexture(material.skin);
        Tessellator t=Tessellator.instance;
        t.startDrawingQuads();
        // Sign and silver use the same locks. Never overlap two identical shells.
        if(from==to || from.loose && to.loose) {
            locks(t,from,material,1,color,r,g,b,alpha);
        } else {
            boolean related=from.spiked && to.spiked;
            float out=1-ramp(phase,related?.61F:.535F,.93F);
            float in=ramp(phase,related?.30F:.145F,related?.62F:.735F);
            if(out>.03F) locks(t,from,material,out,color,r,g,b,alpha);
            if(in>.03F) locks(t,to,material,in,color,r,g,b,alpha);
        }
        t.draw();
    }

    private void locks(Tessellator t,Mesh mesh,Mesh material,float grow,boolean color,
                       float r,float g,float b,float alpha) {
        float lift=to.base ? 0 : ramp(phase,.05F,.60F)*(1-ramp(phase,.62F,.96F));
        float settle=ramp(phase,.74F,.97F)*(1-ramp(phase,.97F,1.30F));
        float flare=mesh.loose?.55F:1;
        float length=1;
        if(mesh.longHair && from!=to)
            length=mesh==to ? ramp(phase,.39F,1) : 1-ramp(phase,.17F,.77F);
        int index=0;
        for(Vertex v:mesh.locks) {
            // A common field for neighbouring cubes keeps the joints between
            // sections of one spike together. Tips lag behind the roots.
            float up=lift*flare*v.reach;
            float kick=settle*v.reach;
            float x=v.x*(1-.16F*up+.067F*kick);
            float y=v.y+up*(mesh.base?4.2F:2.3F)+kick*.67F;
            float z=v.z+up*.95F;
            if(mesh.longHair && v.z>3) {
                float tail=ramp(v.z,3,7);
                float fold=tail*(1-length);
                y+=(1.4F-y)*fold;
                z+=(3.5F-z)*fold+tail*kick*1.5F;
                x*=1-.2F*fold;
            }
            point.set(x*grow/16,(29+y*grow)/16,z*grow/16);
            head.transform(point);
            normals.transform(v.normal,normal);
            float wave=phase-.39F*v.reach;
            float mix=color ? ramp(wave,.17F,.53F) : 1;
            // The packed skins use different atlas sizes and islands. Take
            // entire quads from real hair on each skin, never sample face UVs.
            Vertex uv=material.locks[index++ % material.locks.length];
            t.setNormal(normal.x,normal.y,normal.z);
            t.setColorRGBA_F(r,g,b,alpha*mix);
            t.addVertexWithUV(point.x,point.y,point.z,uv.u,uv.v);
        }
    }
}
