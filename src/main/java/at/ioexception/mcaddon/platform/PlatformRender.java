package at.ioexception.mcaddon.platform;

import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.entity.LivingEntity;

/** The drawing calls whose spelling differs between versions: render types, poses, the heads-up display and the GPU. */
public final class PlatformRender {
    private PlatformRender() {
    }

    /**
     * The render type a Bedrock material asks for.
     *
     * Bedrock's entity materials disable culling by default and use an alpha test, which is Java's
     * cutout-no-cull; a material that asks for blending gets a translucent type, and one that glows
     * gets the emissive variant. 26 swapped two of the names: its `entityCutout` is the one that
     * does not cull, and `entityCutoutNoCull` is gone.
     */
    public static RenderType renderType(Identifier texture, boolean blend, boolean cull,
        boolean emissive) {
        if (emissive) return RenderTypes.entityTranslucentEmissive(texture);
        if (blend) return RenderTypes.entityTranslucent(texture);
        return cull ? RenderTypes.entityCutoutCull(texture) : RenderTypes.entityCutout(texture);
    }

    /**
     * The render type of a pass drawn only where a mask keeps a texel: Java's ender dragon dissolve,
     * an alpha test that also drops a texel where the mask's alpha is over the vertex colour's.
     * Before 26 there is no such type, and the pass is drawn whole.
     */
    public static RenderType dissolvingRenderType(Identifier texture, Identifier mask) {
        //? if >=26 {
        return RenderTypes.entityCutoutDissolve(texture, mask);
        //?} else {
        /*return RenderTypes.entityCutout(texture);
        *///?}
    }

    /** Turns a pose stack. 26.3 gave the turn a name of its own. */
    public static void rotate(com.mojang.blaze3d.vertex.PoseStack poseStack, org.joml.Quaternionf turn) {
        //? if >=26.3 {
        /*poseStack.rotate(turn);
        *///?} else {
        poseStack.mulPose(turn);
        //?}
    }

    /** Multiplies a whole transform onto a pose stack. 1.21 renamed the matrix form of the call. */
    public static void mulPose(com.mojang.blaze3d.vertex.PoseStack poseStack, org.joml.Matrix4f matrix) {
        //? if >=1.21 {
        poseStack.mulPose(matrix);
        //?} else {
        /*poseStack.mulPoseMatrix(matrix);
        *///?}
    }

    /**
     * What a layer drawn over the heads-up display or a screen may do: fill a rectangle, write a line,
     * draw a mob and stretch a whole texture over a rectangle.
     */
    public interface Painter {
        int width();

        int height();

        void fill(int left, int top, int right, int bottom, int argb);

        /** Writes one line with a shadow under it, in the game's own font. */
        void text(String line, int left, int top, int argb);

        /** Writes one line as {@link #text(String, int, int, int)} does, keeping the styles it carries. */
        void text(net.minecraft.util.FormattedCharSequence line, int left, int top, int argb);

        /**
         * Draws a mob standing in a box the way the inventory draws the player, turned to look at a
         * point `lookX` and `lookY` from the middle of the box.
         */
        void entity(LivingEntity entity, int left, int top, int right, int bottom, int size, float lookX,
            float lookY);

        /** Stretches the whole of a texture over a rectangle. */
        void image(Identifier texture, int left, int top, int width, int height);

        /** Draws an item's icon, 16 pixels square, the way a slot draws it. */
        void item(net.minecraft.world.item.ItemStack stack, int left, int top);
    }

    /**
     * Where a point in the world lands on the heads-up display, in its own scaled units, or null for a
     * point behind the camera.
     *
     * Before 26 the camera keeps no field of view of its own, so the player's chosen one stands in
     * for it there, which leaves out what sprinting or a spyglass does to it.
     */
    public static float[] onScreen(net.minecraft.world.phys.Vec3 point, int width, int height) {
        net.minecraft.client.Minecraft client = net.minecraft.client.Minecraft.getInstance();
        //? if >=26.2 {
        net.minecraft.client.Camera camera = client.gameRenderer.mainCamera();
        org.joml.Vector3fc forward = camera.forwardVector();
        org.joml.Vector3fc up = camera.upVector();
        org.joml.Vector3fc left = camera.leftVector();
        float fov = camera.getFov();
        //?} elif >=26 {
        /*net.minecraft.client.Camera camera = client.gameRenderer.getMainCamera();
        org.joml.Vector3fc forward = camera.forwardVector();
        org.joml.Vector3fc up = camera.upVector();
        org.joml.Vector3fc left = camera.leftVector();
        float fov = camera.getFov();
        *///?} else {
        /*net.minecraft.client.Camera camera = client.gameRenderer.getMainCamera();
        org.joml.Vector3fc forward = camera.getLookVector();
        org.joml.Vector3fc up = camera.getUpVector();
        org.joml.Vector3fc left = camera.getLeftVector();
        float fov = client.options.fov().get();
        *///?}
        net.minecraft.world.phys.Vec3 offset = point.subtract(cameraPosition());
        double depth = offset.x * forward.x() + offset.y * forward.y() + offset.z * forward.z();
        if (depth < 0.05) return null;

        double scale = height / 2.0 / Math.tan(Math.toRadians(fov) / 2) / depth;
        return new float[] {
            (float) (width / 2.0 - (offset.x * left.x() + offset.y * left.y() + offset.z * left.z()) * scale),
            (float) (height / 2.0 - (offset.x * up.x() + offset.y * up.y() + offset.z * up.z()) * scale)};
    }

    /** Draws a layer of this mod's own over everything the heads-up display draws, every frame. */
    public static void drawOverHud(Identifier id, java.util.function.Consumer<Painter> layer) {
        //? if >=26.4 {
        /*net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry.addLast(id, graphics ->
            layer.accept(painter(graphics)));
        *///?} elif >=26 {
        net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry.addLast(id, (graphics, delta) ->
            layer.accept(painter(graphics)));
        //?} else {
        /*net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback.EVENT.register((graphics, delta) ->
            layer.accept(painter(graphics)));
        *///?}
    }

    /** Something a screen draws among its widgets through a painter. */
    public static net.minecraft.client.gui.components.Renderable renderable(
        java.util.function.Consumer<Painter> layer) {
        //? if >=26.4 {
        /*return graphics -> layer.accept(painter(graphics));
        *///?} else {
        return (graphics, mouseX, mouseY, delta) -> layer.accept(painter(graphics));
        //?}
    }

    /**
     * Adds something a screen draws among its widgets, in the order it is added. 26.4 took the
     * screen's own method for it away.
     */
    public static void addRenderable(net.minecraft.client.gui.screens.Screen screen,
        net.minecraft.client.gui.components.Renderable renderable) {
        ((at.ioexception.mcaddon.mixin.ScreenAccessor) screen).mcaddon$renderables().add(renderable);
    }

    //? if >=26 {
    /** Runs a layer against the graphics a widget is handed to draw with. */
    public static void paint(net.minecraft.client.gui.GuiGraphicsExtractor graphics,
        java.util.function.Consumer<Painter> layer) {
        layer.accept(painter(graphics));
    }

    private static Painter painter(net.minecraft.client.gui.GuiGraphicsExtractor graphics) {
        return new Painter() {
            @Override
            public int width() {
                return graphics.guiWidth();
            }

            @Override
            public int height() {
                return graphics.guiHeight();
            }

            @Override
            public void fill(int left, int top, int right, int bottom, int argb) {
                graphics.fill(left, top, right, bottom, argb);
            }

            @Override
            public void text(String line, int left, int top, int argb) {
                graphics.text(net.minecraft.client.Minecraft.getInstance().font, line, left, top, argb, true);
            }

            @Override
            public void text(net.minecraft.util.FormattedCharSequence line, int left, int top, int argb) {
                graphics.text(net.minecraft.client.Minecraft.getInstance().font, line, left, top, argb, true);
            }

            /**
             * 26.4 reads the point looked at from the pointer alone, so the turns the inventory works
             * out from it are worked out here. An add-on entity's render state is no living one, so
             * the turns are put on the entity while its state is made and taken off again after.
             */
            @Override
            public void entity(LivingEntity entity, int left, int top, int right, int bottom, int size,
                float lookX, float lookY) {
                //? if >=26.4 {
                /*float across = (float) Math.atan(-lookX / 40F) * 20F;
                float down = (float) Math.atan(-lookY / 40F) * 20F;
                org.joml.Quaternionf tilt = new org.joml.Quaternionf().rotateX(down * (float) (Math.PI / 180));
                float[] kept = {entity.yBodyRot, entity.yBodyRotO, entity.getYRot(), entity.yRotO, entity.getXRot(),
                    entity.xRotO, entity.yHeadRot, entity.yHeadRotO};
                entity.yBodyRot = entity.yBodyRotO = 180F + across;
                entity.setYRot(180F + 2F * across);
                entity.yRotO = entity.yHeadRot = entity.yHeadRotO = 180F + 2F * across;
                entity.setXRot(-down);
                entity.xRotO = -down;
                net.minecraft.client.renderer.entity.state.EntityRenderState state =
                    net.minecraft.client.Minecraft.getInstance().getEntityRenderDispatcher()
                        .getRenderer(entity).createRenderState(entity, 1F);
                entity.yBodyRot = kept[0];
                entity.yBodyRotO = kept[1];
                entity.setYRot(kept[2]);
                entity.yRotO = kept[3];
                entity.setXRot(kept[4]);
                entity.xRotO = kept[5];
                entity.yHeadRot = kept[6];
                entity.yHeadRotO = kept[7];
                state.shadowPieces.clear();
                state.outlineColor = 0;
                if (state instanceof net.minecraft.client.renderer.entity.state.LivingEntityRenderState living) {
                    if (living.pose == net.minecraft.world.entity.Pose.FALL_FLYING) living.xRot = 0F;
                    living.boundingBoxHeight /= living.scale;
                    living.scale = 1F;
                }
                graphics.entity(state, size, new org.joml.Vector3f(0F, state.boundingBoxHeight / 2F + 0.0625F, 0F),
                    new org.joml.Quaternionf().rotateZ((float) Math.PI).mul(tilt), tilt, left, top, right, bottom);
                *///?} else {
                net.minecraft.client.gui.screens.inventory.InventoryScreen.extractEntityInInventoryFollowsMouse(
                    graphics, left, top, right, bottom, size, 0.0625F,
                    (left + right) / 2F + lookX, (top + bottom) / 2F + lookY, entity);
                //?}
            }

            @Override
            public void image(Identifier texture, int left, int top, int width, int height) {
                graphics.blit(texture, left, top, left + width, top + height, 0, 1, 0, 1);
            }

            @Override
            public void item(net.minecraft.world.item.ItemStack stack, int left, int top) {
                graphics.item(stack, left, top);
            }
        };
    }
    //?} else {
    /*private static Painter painter(net.minecraft.client.gui.GuiGraphics graphics) {
        return new Painter() {
            @Override
            public int width() {
                return graphics.guiWidth();
            }

            @Override
            public int height() {
                return graphics.guiHeight();
            }

            @Override
            public void fill(int left, int top, int right, int bottom, int argb) {
                graphics.fill(left, top, right, bottom, argb);
            }

            @Override
            public void text(String line, int left, int top, int argb) {
                graphics.drawString(net.minecraft.client.Minecraft.getInstance().font, line, left, top, argb, true);
            }

            @Override
            public void text(net.minecraft.util.FormattedCharSequence line, int left, int top, int argb) {
                graphics.drawString(net.minecraft.client.Minecraft.getInstance().font, line, left, top, argb, true);
            }

            @Override
            public void entity(LivingEntity entity, int left, int top, int right, int bottom, int size,
                float lookX, float lookY) {
                //? if >=1.21 {
                net.minecraft.client.gui.screens.inventory.InventoryScreen.renderEntityInInventoryFollowsMouse(
                    graphics, left, top, right, bottom, size, 0.0625F,
                    (left + right) / 2F + lookX, (top + bottom) / 2F + lookY, entity);
                //?} else {
                /^net.minecraft.client.gui.screens.inventory.InventoryScreen.renderEntityInInventoryFollowsMouse(
                    graphics, (left + right) / 2, bottom, size, -lookX, -lookY, entity);
                ^///?}
            }

            @Override
            public void image(Identifier texture, int left, int top, int width, int height) {
                graphics.blit(texture, left, top, 0, 0, width, height, width, height);
            }

            @Override
            public void item(net.minecraft.world.item.ItemStack stack, int left, int top) {
                graphics.renderItem(stack, left, top);
            }
        };
    }
    *///?}

    /**
     * Paints a pack's dyeable items in the colour they carry.
     *
     * From 1.21.4 the colour is a tint named in the item's own definition file, which the converter
     * writes, so nothing is registered here. 1.21 reads tints from a colour provider instead, and
     * 1.20.1 has no dyed colour on a stack at all.
     */
    public static void registerDyeTint(java.util.List<Item> items) {
        //? if >=1.21 && <26 {
        /*if (items.isEmpty()) return;

        // 0xA06540 is the leather brown a stack carrying no colour of its own falls back to.
        net.fabricmc.fabric.api.client.rendering.v1.ColorProviderRegistry.ITEM.register(
            (stack, layer) -> layer == 0
                ? net.minecraft.world.item.component.DyedItemColor.getOrDefault(stack, 0xA06540)
                : -1,
            items.toArray(new Item[0]));
        *///?}
    }

    /**
     * Gives blocks a material instance tints Java's colour for each tint method, by the tint index
     * the converter wrote, which is the method's place in {@link
     * at.ioexception.mcaddon.bedrock.behaviour.MaterialTint.Method}. Java colours birch and spruce
     * leaves with a constant, so `birch_foliage` and `evergreen_foliage` are those constants.
     */
    public static void registerBlockTints(java.util.List<net.minecraft.world.level.block.Block> blocks) {
        //? if >=26 {
        if (blocks.isEmpty()) return;

        net.fabricmc.fabric.api.client.rendering.v1.BlockColorRegistry.register(java.util.List.of(
            net.minecraft.client.color.block.BlockTintSources.constant(-1),
            net.minecraft.client.color.block.BlockTintSources.foliage(),
            net.minecraft.client.color.block.BlockTintSources.constant(
                net.minecraft.world.level.FoliageColor.FOLIAGE_BIRCH),
            net.minecraft.client.color.block.BlockTintSources.constant(
                net.minecraft.world.level.FoliageColor.FOLIAGE_EVERGREEN),
            net.minecraft.client.color.block.BlockTintSources.dryFoliage(),
            net.minecraft.client.color.block.BlockTintSources.grass(),
            net.minecraft.client.color.block.BlockTintSources.water()),
            blocks.toArray(new net.minecraft.world.level.block.Block[0]));
        //?}
    }

    /**
     * Tells the client how to draw one entity type. From 26.4 the renderers are a registry of the
     * client's own, frozen once the client has started, and Fabric's registry of them is gone.
     */
    public static <T extends net.minecraft.world.entity.Entity> void registerEntityRenderer(
        net.minecraft.world.entity.EntityType<T> type,
        net.minecraft.client.renderer.entity.EntityRendererProvider<T> provider) {
        //? if >=26.4 {
        /*at.ioexception.mcaddon.registry.RegistryEdits.alsoWrites(
            net.minecraft.client.core.registries.BuiltInClientRegistries.ENTITY_RENDERER);
        // A registry refuses one value under two names, and every add-on type shares one constructor.
        net.minecraft.client.renderer.entity.EntityRendererProvider<T> own = context -> provider.create(context);
        at.ioexception.mcaddon.registry.RegistryEdits.adding(() ->
            net.minecraft.client.renderer.entity.EntityRenderers.register(
                net.minecraft.client.core.registries.BuiltInClientRegistries.ENTITY_RENDERER, type, own));
        *///?} else {
        net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry.register(type, provider);
        //?}
    }

    /**
     * Tells the client how to make one kind of particle.
     *
     * Fabric renamed both the registry and the sprite set it hands over in 26, and the sprite set is
     * the game's own interface in both, so only the name of the registry differs here. From 26.4
     * Fabric writes the provider into a registry of the client's own, frozen once the client has
     * started.
     */
    public static void registerParticle(net.minecraft.core.particles.SimpleParticleType type,
        java.util.function.Function<net.minecraft.client.particle.SpriteSet,
            net.minecraft.client.particle.ParticleProvider<net.minecraft.core.particles.SimpleParticleType>>
            provider) {
        //? if >=26.4 {
        /*at.ioexception.mcaddon.registry.RegistryEdits.alsoWrites(
            net.minecraft.client.core.registries.BuiltInClientRegistries.PARTICLE_PROVIDER);
        at.ioexception.mcaddon.registry.RegistryEdits.adding(() ->
            net.fabricmc.fabric.api.client.particle.v1.ParticleProviderRegistry.getInstance()
                .register(type, provider::apply));
        *///?} elif >=26 {
        net.fabricmc.fabric.api.client.particle.v1.ParticleProviderRegistry.getInstance()
            .register(type, provider::apply);
        //?} else {
        /*net.fabricmc.fabric.api.client.particle.v1.ParticleFactoryRegistry.getInstance()
            .register(type, provider::apply);
        *///?}
    }

    /** The picture the game draws into, which 26.2 moved from the client onto its renderer. */
    public static com.mojang.blaze3d.pipeline.RenderTarget mainRenderTarget(
        net.minecraft.client.Minecraft client) {
        //? if >=26.2 {
        return client.gameRenderer.mainRenderTarget();
        //?} else {
        /*return client.getMainRenderTarget();
        *///?}
    }

    /** Whether a boss bar darkens the world with fog, which 26.2 asks the heads-up display. */
    public static boolean bossWorldFog(net.minecraft.client.Minecraft client) {
        //? if >=26.2 {
        return client.gui.hud.getBossOverlay().shouldCreateWorldFog();
        //?} else {
        /*return client.gui.getBossOverlay().shouldCreateWorldFog();
        *///?}
    }

    /** What F1 does. 26.2 keeps it on the heads-up display as a toggle rather than as an option. */
    public static void hideHud(net.minecraft.client.Minecraft client, boolean hidden) {
        //? if >=26.2 {
        if (client.gui.hud.isHidden() != hidden) client.gui.hud.toggle();
        //?} else {
        /*client.options.hideGui = hidden;
        *///?}
    }

    /** Whether the game draws with OpenGL where it offers Vulkan, which it does from 26.2. */
    public static boolean drawsWithOpenGlBesideVulkan() {
        //? if >=26.2 {
        return "OpenGL".equals(com.mojang.blaze3d.systems.RenderSystem.getDevice().getDeviceInfo().backendName());
        //?} else {
        /*return false;
        *///?}
    }

    /** What F3 and A do: every section is meshed again. 26.2 moved it to the level extractor. */
    public static void rebuildSections(net.minecraft.client.Minecraft client) {
        //? if >=26.2 {
        client.levelExtractor.allChanged();
        //?} else {
        /*client.levelRenderer.allChanged();
        *///?}
    }

    /** Meshes one section again. 26.2 moved it to the level extractor. */
    public static void rebuildSection(net.minecraft.client.Minecraft client, int x, int y, int z) {
        //? if >=26.2 {
        client.levelExtractor.setSectionDirty(x, y, z);
        //?} else {
        /*client.levelRenderer.setSectionDirty(x, y, z);
        *///?}
    }

    /**
     * Where the player is looking from.
     *
     * Both accessors lost their `get` prefix on the way to 26, but not in the same release: the
     * camera's own did first and the renderer's followed in 26.2.
     */
    public static net.minecraft.world.phys.Vec3 cameraPosition() {
        //? if >=26.2 {
        return net.minecraft.client.Minecraft.getInstance().gameRenderer.mainCamera().position();
        //?} elif >=26 {
        /*return net.minecraft.client.Minecraft.getInstance().gameRenderer.getMainCamera().position();
        *///?} else {
        /*return net.minecraft.client.Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        *///?}
    }

    /** Which way the player is looking, the turn a name tag is drawn at to face them. */
    public static net.minecraft.client.Camera mainCamera(net.minecraft.client.Minecraft client) {
        //? if >=26.2 {
        return client.gameRenderer.mainCamera();
        //?} else {
        /*return client.gameRenderer.getMainCamera();
        *///?}
    }

    /** What the camera stands in, which decides the fog it is drawn with. */
    public static net.minecraft.world.level.material.FogType fogType(net.minecraft.client.Camera camera) {
        //? if >=26.4 {
        /*return camera.getFogType();
        *///?} else {
        return camera.getFluidInCamera();
        //?}
    }

    public static org.joml.Quaternionf cameraRotation() {
        //? if >=26.2 {
        return net.minecraft.client.Minecraft.getInstance().gameRenderer.mainCamera().rotation();
        //?} else {
        /*return net.minecraft.client.Minecraft.getInstance().gameRenderer.getMainCamera().rotation();
        *///?}
    }

    /**
     * The plate behind a line of world text, from its corners in the text's own units.
     *
     * 26.3 submits the plate itself; before it, the plate is a quad in Java's text background
     * render type.
     */
    public static void submitTextBackground(net.minecraft.client.renderer.SubmitNodeCollector collector,
        com.mojang.blaze3d.vertex.PoseStack poseStack, float left, float top, float right, float bottom, float depth,
        int colour, net.minecraft.client.gui.Font.DisplayMode mode, int light) {
        //? if >=26.3 {
        /*poseStack.pushPose();
        poseStack.translate(0, 0, depth);
        collector.submitTextBackground(poseStack, left, top, right, bottom, colour, mode, light);
        poseStack.popPose();
        *///?} else {
        collector.submitCustomGeometry(poseStack, mode == net.minecraft.client.gui.Font.DisplayMode.SEE_THROUGH
                ? net.minecraft.client.renderer.rendertype.RenderTypes.textBackgroundSeeThrough()
                : net.minecraft.client.renderer.rendertype.RenderTypes.textBackground(),
            (pose, buffer) -> {
                buffer.addVertex(pose, left, top, depth).setColor(colour).setLight(light);
                buffer.addVertex(pose, left, bottom, depth).setColor(colour).setLight(light);
                buffer.addVertex(pose, right, bottom, depth).setColor(colour).setLight(light);
                buffer.addVertex(pose, right, top, depth).setColor(colour).setLight(light);
            });
        //?}
    }

    //? if >=26.4 {
    /*/^*
     * A pipeline drawing one screen covering triangle from no vertices, reading textures and one
     * uniform block. 26.4 moved the pipeline back to `com.mojang.blaze3d.pipeline`, and a render
     * pass names the layout of its attachments, which is where the target's format is stated. What it
     * draws is blended over the target by its alpha where `blended`.
     ^/
    public static com.mojang.blaze3d.pipeline.RenderPipeline screenPipeline(Identifier location,
        Identifier fragmentShader, boolean blended, boolean sixteenBits, String uniformBlock, String... samplers) {
        var layout = com.mojang.renderpearl.api.pipeline.BindGroupLayout.builder();
        for (String sampler : samplers) {
            layout.withUniform(sampler, com.mojang.renderpearl.api.pipeline.UniformType.COMBINED_IMAGE_SAMPLER);
        }
        layout.withUniform(uniformBlock, com.mojang.renderpearl.api.pipeline.UniformType.UNIFORM_BUFFER);
        return com.mojang.blaze3d.pipeline.RenderPipeline.builder()
            .withLocation(location)
            .withVertexShader(Identifier.withDefaultNamespace("core/screentriangle"))
            .withFragmentShader(fragmentShader)
            .withBindGroupLayout(layout.build())
            .withDepthStencilState(java.util.Optional.empty())
            .withCull(false)
            .withColorTargetState(blended
                ? new com.mojang.renderpearl.api.pipeline.ColorTargetState(
                    com.mojang.renderpearl.api.pipeline.BlendFunction.TRANSLUCENT)
                : com.mojang.renderpearl.api.pipeline.ColorTargetState.DEFAULT)
            .withPrimitiveTopology(com.mojang.renderpearl.api.pipeline.PrimitiveTopology.TRIANGLES)
            .build();
    }

    /^* A holder of its own, so a dedicated server never loads the client class it names. ^/
    private static final class SixteenBits {
        private static final com.mojang.renderpearl.api.pipeline.RenderPassLayout LAYOUT =
            com.mojang.renderpearl.api.pipeline.RenderPassLayout.simple("mcaddon sixteen bits",
                com.mojang.renderpearl.api.GpuFormat.RGBA16_FLOAT);
    }

    public static com.mojang.renderpearl.api.commands.RenderPass screenPass(
        com.mojang.renderpearl.api.commands.CommandEncoder encoder, java.util.function.Supplier<String> label,
        com.mojang.renderpearl.api.textures.GpuTextureView colour) {
        return encoder.createRenderPass(label,
            colour.texture().getFormat() == com.mojang.renderpearl.api.GpuFormat.RGBA16_FLOAT ? SixteenBits.LAYOUT
                : net.minecraft.client.renderer.RenderPassLayouts.COLOR_ONLY,
            colour, java.util.Optional.empty());
    }

    public static void drawScreenTriangle(com.mojang.renderpearl.api.commands.RenderPass pass) {
        pass.draw(3, 1, 0, 0);
    }
    *///?} elif >=26.3 {
    /*/^*
     * A pipeline drawing one screen covering triangle from no vertices, reading textures and one
     * uniform block. 26.3 moved the device API into a package of its own and declares a sampler as
     * one more uniform of its layout. What it draws is blended over
     * the target by its alpha where `blended`, into sixteen bits a channel where `sixteenBits`.
     ^/
    public static com.mojang.renderpearl.api.pipeline.RenderPipeline screenPipeline(Identifier location,
        Identifier fragmentShader, boolean blended, boolean sixteenBits, String uniformBlock, String... samplers) {
        var layout = com.mojang.renderpearl.api.pipeline.BindGroupLayout.builder();
        for (String sampler : samplers) {
            layout.withUniform(sampler, com.mojang.renderpearl.api.pipeline.UniformType.COMBINED_IMAGE_SAMPLER);
        }
        layout.withUniform(uniformBlock, com.mojang.renderpearl.api.pipeline.UniformType.UNIFORM_BUFFER);
        return com.mojang.renderpearl.api.pipeline.RenderPipeline.builder()
            .withLocation(location)
            .withVertexShader(Identifier.withDefaultNamespace("core/screenquad"))
            .withFragmentShader(fragmentShader)
            .withBindGroupLayout(layout.build())
            .withDepthStencilState(java.util.Optional.empty())
            .withCull(false)
            .withColorTargetState(blended
                ? new com.mojang.renderpearl.api.pipeline.ColorTargetState(
                    com.mojang.renderpearl.api.pipeline.BlendFunction.TRANSLUCENT)
                : sixteenBits ? new com.mojang.renderpearl.api.pipeline.ColorTargetState(java.util.Optional.empty(),
                    com.mojang.renderpearl.api.GpuFormat.RGBA16_FLOAT,
                    com.mojang.renderpearl.api.pipeline.ColorTargetState.WRITE_ALL)
                : com.mojang.renderpearl.api.pipeline.ColorTargetState.DEFAULT)
            .withPrimitiveTopology(com.mojang.renderpearl.api.pipeline.PrimitiveTopology.TRIANGLES)
            .build();
    }

    public static com.mojang.renderpearl.api.commands.RenderPass screenPass(
        com.mojang.renderpearl.api.commands.CommandEncoder encoder, java.util.function.Supplier<String> label,
        com.mojang.renderpearl.api.textures.GpuTextureView colour) {
        return encoder.createRenderPass(label, colour, java.util.Optional.empty());
    }

    public static void drawScreenTriangle(com.mojang.renderpearl.api.commands.RenderPass pass) {
        pass.draw(3, 1, 0, 0);
    }
    *///?} elif >=26.2 {
    /**
     * A pipeline drawing one screen covering triangle from no vertices, reading textures and one
     * uniform block. 26.2 groups a pipeline's bindings into layouts and names its topology alone.
     * What it draws is blended over the target by its alpha where `blended`, into sixteen bits a
     * channel where `sixteenBits`.
     */
    public static com.mojang.blaze3d.pipeline.RenderPipeline screenPipeline(Identifier location,
        Identifier fragmentShader, boolean blended, boolean sixteenBits, String uniformBlock, String... samplers) {
        var layout = com.mojang.blaze3d.pipeline.BindGroupLayout.builder();
        for (String sampler : samplers) {
            layout.withSampler(sampler);
        }
        layout.withUniform(uniformBlock, com.mojang.blaze3d.shaders.UniformType.UNIFORM_BUFFER);
        return com.mojang.blaze3d.pipeline.RenderPipeline.builder()
            .withLocation(location)
            .withVertexShader(Identifier.withDefaultNamespace("core/screenquad"))
            .withFragmentShader(fragmentShader)
            .withBindGroupLayout(layout.build())
            .withDepthStencilState(java.util.Optional.empty())
            .withCull(false)
            .withColorTargetState(blended
                ? new com.mojang.blaze3d.pipeline.ColorTargetState(
                    com.mojang.blaze3d.pipeline.BlendFunction.TRANSLUCENT)
                : sixteenBits ? new com.mojang.blaze3d.pipeline.ColorTargetState(java.util.Optional.empty(),
                    com.mojang.blaze3d.GpuFormat.RGBA16_FLOAT, com.mojang.blaze3d.pipeline.ColorTargetState.WRITE_ALL)
                : com.mojang.blaze3d.pipeline.ColorTargetState.DEFAULT)
            .withPrimitiveTopology(com.mojang.blaze3d.PrimitiveTopology.TRIANGLES)
            .build();
    }

    public static com.mojang.blaze3d.systems.RenderPass screenPass(com.mojang.blaze3d.systems.CommandEncoder encoder,
        java.util.function.Supplier<String> label, com.mojang.blaze3d.textures.GpuTextureView colour) {
        return encoder.createRenderPass(label, colour, java.util.Optional.empty());
    }

    public static void drawScreenTriangle(com.mojang.blaze3d.systems.RenderPass pass) {
        pass.draw(3, 1, 0, 0);
    }
    //?} elif >=26 {
    /*/^* What it draws is blended over the target by its alpha where `blended`. 26.1.2 has one target format. ^/
    public static com.mojang.blaze3d.pipeline.RenderPipeline screenPipeline(Identifier location,
        Identifier fragmentShader, boolean blended, boolean sixteenBits, String uniformBlock, String... samplers) {
        var builder = com.mojang.blaze3d.pipeline.RenderPipeline.builder()
            .withLocation(location)
            .withVertexShader(Identifier.withDefaultNamespace("core/screenquad"))
            .withFragmentShader(fragmentShader);
        for (String sampler : samplers) {
            builder.withSampler(sampler);
        }
        return builder
            .withUniform(uniformBlock, com.mojang.blaze3d.shaders.UniformType.UNIFORM_BUFFER)
            .withDepthStencilState(java.util.Optional.empty())
            .withCull(false)
            .withColorTargetState(blended
                ? new com.mojang.blaze3d.pipeline.ColorTargetState(
                    com.mojang.blaze3d.pipeline.BlendFunction.TRANSLUCENT)
                : com.mojang.blaze3d.pipeline.ColorTargetState.DEFAULT)
            .withVertexFormat(com.mojang.blaze3d.vertex.DefaultVertexFormat.EMPTY,
                com.mojang.blaze3d.vertex.VertexFormat.Mode.TRIANGLES)
            .build();
    }

    public static com.mojang.blaze3d.systems.RenderPass screenPass(com.mojang.blaze3d.systems.CommandEncoder encoder,
        java.util.function.Supplier<String> label, com.mojang.blaze3d.textures.GpuTextureView colour) {
        return encoder.createRenderPass(label, colour, java.util.OptionalInt.empty());
    }

    public static void drawScreenTriangle(com.mojang.blaze3d.systems.RenderPass pass) {
        pass.draw(0, 3);
    }
    *///?}

    /** The colour of the sky light at the camera times how strong it is, as the lightmap takes them. */
    public static org.joml.Vector3f skyLight(net.minecraft.client.Camera camera, float partialTicks) {
        net.minecraft.world.attribute.EnvironmentAttributeProbe probe = camera.attributeProbe();
        float factor = probe.getValue(net.minecraft.world.attribute.EnvironmentAttributes.SKY_LIGHT_FACTOR,
            partialTicks);
        //? if >=26.3 {
        /*return new org.joml.Vector3f(probe.getValue(
            net.minecraft.world.attribute.EnvironmentAttributes.SKY_LIGHT_COLOR, partialTicks)).mul(factor);
        *///?} else {
        return net.minecraft.util.ARGB.vector3fFromRGB24(probe.getValue(
            net.minecraft.world.attribute.EnvironmentAttributes.SKY_LIGHT_COLOR, partialTicks)).mul(factor);
        //?}
    }

    /** Java's sky colour at the camera, sRGB. */
    public static org.joml.Vector3f skyColour(net.minecraft.client.Camera camera, float partialTicks) {
        net.minecraft.world.attribute.EnvironmentAttributeProbe probe = camera.attributeProbe();
        //? if >=26.3 {
        /*return new org.joml.Vector3f(probe.getValue(
            net.minecraft.world.attribute.EnvironmentAttributes.SKY_COLOR, partialTicks));
        *///?} else {
        return net.minecraft.util.ARGB.vector3fFromRGB24(probe.getValue(
            net.minecraft.world.attribute.EnvironmentAttributes.SKY_COLOR, partialTicks));
        //?}
    }

    /** Java's fog colour at the camera, the horizon it faces, sRGB. */
    public static org.joml.Vector3f fogColour(net.minecraft.client.Camera camera, float partialTicks) {
        net.minecraft.world.attribute.EnvironmentAttributeProbe probe = camera.attributeProbe();
        //? if >=26.3 {
        /*return new org.joml.Vector3f(probe.getValue(
            net.minecraft.world.attribute.EnvironmentAttributes.FOG_COLOR, partialTicks));
        *///?} else {
        return net.minecraft.util.ARGB.vector3fFromRGB24(probe.getValue(
            net.minecraft.world.attribute.EnvironmentAttributes.FOG_COLOR, partialTicks));
        //?}
    }

    /**
     * The height of the bottom of Java's clouds at the camera, or null where Java draws none: the
     * player turned them off, or the cloud colour there is wholly clear, as in the Nether.
     */
    public static Float cloudHeight(net.minecraft.client.Minecraft client, net.minecraft.client.Camera camera,
        float partialTicks) {
        if (client.options.getCloudStatus() == net.minecraft.client.CloudStatus.OFF) return null;
        net.minecraft.world.attribute.EnvironmentAttributeProbe probe = camera.attributeProbe();
        //? if >=26.3 {
        /*float alpha = probe.getValue(net.minecraft.world.attribute.EnvironmentAttributes.CLOUD_COLOR,
            partialTicks).w();
        *///?} else {
        float alpha = net.minecraft.util.ARGB.alpha(probe.getValue(
            net.minecraft.world.attribute.EnvironmentAttributes.CLOUD_COLOR, partialTicks));
        //?}
        if (alpha <= 0) return null;
        return probe.getValue(net.minecraft.world.attribute.EnvironmentAttributes.CLOUD_HEIGHT, partialTicks);
    }

    /**
     * The atlas sprite a block's own particles are cut from.
     *
     * 26 moved the question from the block renderer to the model manager, and answers it with the
     * material the sprite belongs to rather than with the sprite.
     */
    public static net.minecraft.client.renderer.texture.TextureAtlasSprite blockParticleSprite(
        net.minecraft.world.level.block.state.BlockState state) {
        //? if >=26 {
        return net.minecraft.client.Minecraft.getInstance().getModelManager()
            .getBlockStateModelSet().getParticleMaterial(state).sprite();
        //?} else {
        /*return net.minecraft.client.Minecraft.getInstance().getBlockRenderer()
            .getBlockModelShaper().getParticleIcon(state);
        *///?}
    }
}
