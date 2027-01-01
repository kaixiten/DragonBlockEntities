package com.dragonblockentities.client;

import com.dragonblockentities.internal.gecko.geo.render.built.*;
import com.dragonblockentities.internal.gecko.resource.GeckoLibCache;
import com.dragonblockentities.model.ModelAssets;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.entity.Entity;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;

/** Draw the same head, handle and bands as the hand-held mesh, independent of hand animation. */
final class HammerRenderer extends Render {
    private static final ResourceLocation TEXTURE=ModelAssets.skin("tamagami_3");
    @Override protected ResourceLocation getEntityTexture(Entity entity) { return TEXTURE; }

    @Override public void doRender(Entity entity,double x,double y,double z,float yaw,float partial) {
        GeoModel model=GeckoLibCache.getInstance().model(ModelAssets.packagedGeometry("tamagami_3"));
        GeoBone hammer=model==null ? null : model.getBone("hammer").orElse(null);
        if (hammer==null || hammer.childCubes.isEmpty()) return;
        GeoCube head=hammer.childCubes.get(0);
        float cx=0,cy=0,cz=0;
        int count=0;
        for (GeoQuad quad:head.quads) if (quad!=null) for (GeoVertex v:quad.vertices) {
            cx+=v.position.x; cy+=v.position.y; cz+=v.position.z; count++;
        }
        if (count==0) return;
        GL11.glPushMatrix();
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_CURRENT_BIT);
        try {
            GL11.glTranslated(x,y,z);
            // The mesh points up (+Y). Align the head with the original throw
            // and let the handle lead the catch without a half turn.
            GL11.glRotatef(-entity.rotationYaw,0,1,0);
            GL11.glRotatef(90F+entity.rotationPitch,1,0,0);
            GL11.glTranslatef(-cx/count,-cy/count,-cz/count);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glColor4f(1,1,1,1);
            bindEntityTexture(entity);
            Tessellator tess=Tessellator.instance;
            tess.startDrawingQuads();
            for (GeoCube cube:hammer.childCubes) for (GeoQuad quad:cube.quads) if (quad!=null) {
                tess.setNormal(quad.normal.getX(),quad.normal.getY(),quad.normal.getZ());
                for (GeoVertex v:quad.vertices)
                    tess.addVertexWithUV(v.position.x,v.position.y,v.position.z,v.textureU,v.textureV);
            }
            tess.draw();
        } finally {
            GL11.glPopAttrib();
            GL11.glPopMatrix();
        }
    }
}
