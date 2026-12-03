$ErrorActionPreference = "Stop"
Add-Type -AssemblyName System.Drawing
Add-Type -AssemblyName System.IO.Compression.FileSystem

$stage = Join-Path $env:TEMP ("breachable_rework_" + [Guid]::NewGuid().ToString("N"))
New-Item -ItemType Directory -Path $stage | Out-Null
$utf8NoBom = New-Object System.Text.UTF8Encoding($false)

function Write-TextFile([string]$rel, [string]$content) {
    $full = Join-Path $stage $rel
    [System.IO.Directory]::CreateDirectory([System.IO.Path]::GetDirectoryName($full)) | Out-Null
    [System.IO.File]::WriteAllText($full, $content, $utf8NoBom)
}

function Save-Png([string]$rel, [int]$w, [int]$h, [scriptblock]$pixelFn) {
    $full = Join-Path $stage $rel
    [System.IO.Directory]::CreateDirectory([System.IO.Path]::GetDirectoryName($full)) | Out-Null
    $bmp = New-Object System.Drawing.Bitmap($w, $h, [System.Drawing.Imaging.PixelFormat]::Format32bppArgb)
    for ($y = 0; $y -lt $h; $y++) {
        for ($x = 0; $x -lt $w; $x++) {
            $rgb = & $pixelFn $x $y
            $r = [Math]::Min(255, [Math]::Max(0, [int]$rgb[0]))
            $g = [Math]::Min(255, [Math]::Max(0, [int]$rgb[1]))
            $b = [Math]::Min(255, [Math]::Max(0, [int]$rgb[2]))
            $bmp.SetPixel($x, $y, [System.Drawing.Color]::FromArgb(255, $r, $g, $b))
        }
    }
    $bmp.Save($full, [System.Drawing.Imaging.ImageFormat]::Png)
    $bmp.Dispose()
}

# --- 1. Java-Klassen ---
$reinforcementBlockJava = @'
package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

public class ReinforcementBlock extends Block {

    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final EnumProperty<Section> SECTION = EnumProperty.create("section", Section.class);
    public static final BooleanProperty ELECTRIFIED = BooleanProperty.create("electrified");

    public enum Section implements StringRepresentable {
        BOTTOM("bottom"),
        MIDDLE("middle"),
        TOP("top");

        private final String name;
        Section(String name) { this.name = name; }

        @Override
        public String getSerializedName() { return this.name; }
    }

    public ReinforcementBlock() {
        super(BlockBehaviour.Properties.of()
                .mapColor(MapColor.METAL)
                .strength(12.0F, 1200.0F)
                .sound(SoundType.METAL)
                .requiresCorrectToolForDrops());
        this.registerDefaultState(this.stateDefinition.any()
                .setValue(FACING, Direction.NORTH)
                .setValue(SECTION, Section.MIDDLE)
                .setValue(ELECTRIFIED, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, SECTION, ELECTRIFIED);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return Shapes.block();
    }

    public static boolean isReinforced(BlockState state) {
        return state != null && state.getBlock() instanceof ReinforcementBlock;
    }
}
'@

$r6DeployAnimHelperJava = @'
package com.example.breachable;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;

public final class R6DeployAnimHelper {

    public static final ResourceLocation SOLID_TEX =
            ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "textures/entity/reinforcement_solid.png");

    private R6DeployAnimHelper() {}

    /**
     * First-Person-Hand-Rig für Wood Barricade UND Castle Panel (reine Spielerhände).
     * 0..42%: Beide Hände ziehen die Barrikade von oben runter.
     * 42..100%: Linker Arm presst diagonal quer gegen die Platte, rechte Hand schlägt 3x an.
     * Rückgabe: {leftX, leftY, leftZ, leftRollDeg, rightX, rightY, rightZ, strikePulse}
     */
    public static float[] computeBarricadeRig(float progress) {
        float p = Mth.clamp(progress, 0.0F, 1.0F);
        if (p < 0.42F) {
            float t = p / 0.42F;
            float y = Mth.lerp(t, 0.40F, -0.16F);
            return new float[] { -0.26F, y, -0.50F, 8.0F, 0.26F, y, -0.50F, 0.0F };
        }

        float phase = (p - 0.42F) / 0.58F;
        int strikeIdx = Math.min(2, (int) (phase * 3.0F));
        float local = (phase * 3.0F) - strikeIdx;

        float targetX = (strikeIdx == 0) ? 0.12F : (strikeIdx == 1 ? 0.30F : 0.18F);
        float targetY = (strikeIdx == 0) ? -0.14F : (strikeIdx == 1 ? -0.02F : -0.26F);

        float thrust;
        float impact = 0.0F;
        if (local < 0.40F) {
            thrust = -0.14F * (local / 0.40F);
        } else if (local < 0.62F) {
            float k = (local - 0.40F) / 0.22F;
            thrust = Mth.lerp(k, -0.14F, 0.16F);
            impact = Mth.sin(k * Mth.PI);
        } else {
            float k = (local - 0.62F) / 0.38F;
            thrust = Mth.lerp(k, 0.16F, 0.0F);
        }

        float leftX = -0.10F;
        float leftY = 0.16F + impact * 0.015F;
        float leftZ = -0.44F;
        float leftRoll = -48.0F;

        float rightX = targetX;
        float rightY = targetY + impact * 0.025F;
        float rightZ = -0.50F - thrust;

        return new float[] { leftX, leftY, leftZ, leftRoll, rightX, rightY, rightZ, impact };
    }

    /**
     * First-Person-Hand-Rig für Wall Reinforcement:
     * 0..38%: Unten greifen & bis Mitte hochwuchten
     * 38..72%: Roten Mittelgriff fassen & bis zur Decke hochziehen
     * 72..100%: Linke Hand stützt links-unten, rechte Hand drückt rot-gelben Kurbelhebel rechts runter
     * Rückgabe: {leftX, leftY, leftZ, rightX, rightY, rightZ, camPitchOffsetDeg}
     */
    public static float[] computeReinforcementRig(float progress) {
        float p = Mth.clamp(progress, 0.0F, 1.0F);
        if (p < 0.38F) {
            float t = p / 0.38F;
            float y = Mth.lerp(t, -0.36F, 0.06F);
            float spread = Mth.lerp(t, 0.14F, 0.28F);
            return new float[] { -spread, y, -0.50F, spread, y, -0.50F, Mth.lerp(t, 14.0F, 0.0F) };
        } else if (p < 0.72F) {
            float t = (p - 0.38F) / 0.34F;
            float y = Mth.lerp(t, -0.10F, 0.24F);
            return new float[] { -0.09F, y, -0.48F, 0.09F, y + 0.02F, -0.48F, Mth.lerp(t, 0.0F, -10.0F) };
        } else {
            float t = (p - 0.72F) / 0.28F;
            float leverArc = Mth.clamp(t * 1.15F, 0.0F, 1.0F);
            float rightY = Mth.lerp(leverArc, 0.26F, -0.16F);
            float rightX = Mth.lerp(leverArc, 0.34F, 0.22F);
            float rightZ = Mth.lerp(Mth.sin(leverArc * Mth.PI), -0.46F, -0.34F);
            return new float[] { -0.30F, -0.22F, -0.46F, rightX, rightY, rightZ, Mth.lerp(leverArc, -6.0F, 4.0F) };
        }
    }

    public static void renderWorldReinforcement(
            PoseStack ps, MultiBufferSource buffer,
            int minX, int minY, int minZ, int maxX, int maxY, int maxZ,
            Direction frontFace, float progress
    ) {
        float p = Mth.clamp(progress, 0.0F, 1.0F);
        float wallHeight = (maxY - minY + 1.0F);
        float riseFrac = p < 0.38F
                ? Mth.lerp(p / 0.38F, 0.08F, 0.52F)
                : (p < 0.72F ? Mth.lerp((p - 0.38F) / 0.34F, 0.52F, 1.00F) : 1.00F);
        float currentTopY = minY + wallHeight * riseFrac;

        VertexConsumer vc = buffer.getBuffer(RenderType.entityCutoutNoCull(SOLID_TEX));
        Matrix4f mat = ps.last().pose();
        int light = LightTexture.FULL_BRIGHT;

        emitWallQuad(vc, mat, minX, maxX, minZ, maxZ, frontFace, 0.03,
                minY, currentTopY, 0.0F, 1.0F, 0.23F, 0.25F, 0.28F, light);

        double barBottom = Math.max(minY, currentTopY - 0.36);
        emitWallQuad(vc, mat, minX, maxX, minZ, maxZ, frontFace, 0.045,
                barBottom, currentTopY, 0.0F, 1.0F, 0.64F, 0.20F, 0.18F, light);

        emitWallQuad(vc, mat, minX, maxX, minZ, maxZ, frontFace, 0.060,
                currentTopY - 0.18, currentTopY - 0.08, 0.38F, 0.62F, 0.44F, 0.34F, 0.26F, light);

        if (riseFrac > 0.30F) {
            for (float h = 0.25F; h < riseFrac - 0.14F; h += 0.28F) {
                double hy = minY + wallHeight * h;
                emitWallQuad(vc, mat, minX, maxX, minZ, maxZ, frontFace, 0.052,
                        hy - 0.07, hy + 0.07, 0.12F, 0.34F, 0.62F, 0.20F, 0.18F, light);
                emitWallQuad(vc, mat, minX, maxX, minZ, maxZ, frontFace, 0.052,
                        hy - 0.07, hy + 0.07, 0.66F, 0.88F, 0.62F, 0.20F, 0.18F, light);
            }
        }

        if (p >= 0.70F) {
            float lockT = Mth.clamp((p - 0.72F) / 0.26F, 0.0F, 1.0F);
            double midY = minY + wallHeight * 0.50;

            emitWallQuad(vc, mat, minX, maxX, minZ, maxZ, frontFace, 0.09,
                    midY - 0.11, midY + 0.11, 0.30F, 0.68F, 0.35F, 0.41F, 0.31F, light);

            float rodLeft = Mth.lerp(lockT, 0.24F, 0.03F);
            emitWallQuad(vc, mat, minX, maxX, minZ, maxZ, frontFace, 0.085,
                    midY - 0.05, midY + 0.05, rodLeft, 0.31F, 0.74F, 0.77F, 0.80F, light);

            double leverTop = Mth.lerp(lockT, midY + 0.68, midY - 0.04);
            double leverBot = Mth.lerp(lockT, midY + 0.02, midY - 0.58);
            double leverOut = 0.14 + Mth.sin(lockT * Mth.PI) * 0.22;
            emitWallQuad(vc, mat, minX, maxX, minZ, maxZ, frontFace, leverOut,
                    Math.min(leverBot, leverTop), Math.max(leverBot, leverTop),
                    0.76F, 0.85F, 0.82F, 0.68F, 0.22F, light);
            emitWallQuad(vc, mat, minX, maxX, minZ, maxZ, frontFace, leverOut + 0.015,
                    Math.min(leverBot, leverTop) + 0.24, Math.max(leverBot, leverTop),
                    0.75F, 0.86F, 0.72F, 0.18F, 0.16F, light);
        }
    }

    private static void emitWallQuad(
            VertexConsumer vc, Matrix4f mat,
            int minX, int maxX, int minZ, int maxZ,
            Direction face, double proud,
            double y0, double y1, float uFrac0, float uFrac1,
            float r, float g, float b, int light
    ) {
        if (y1 <= y0 + 1e-4) return;
        double x0, x1, z0, z1;
        float nx = face.getStepX(), ny = 0.0F, nz = face.getStepZ();

        if (face == Direction.NORTH || face == Direction.SOUTH) {
            double span = (maxX + 1.0) - minX;
            x0 = minX + span * uFrac0;
            x1 = minX + span * uFrac1;
            z0 = z1 = (face == Direction.NORTH) ? (minZ - proud) : (maxZ + 1.0 + proud);
        } else {
            double span = (maxZ + 1.0) - minZ;
            z0 = minZ + span * uFrac0;
            z1 = minZ + span * uFrac1;
            x0 = x1 = (face == Direction.WEST) ? (minX - proud) : (maxX + 1.0 + proud);
        }

        vc.addVertex(mat, (float) x0, (float) y0, (float) z0).setColor(r, g, b, 1.0F).setUv(0.0F, 1.0F)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, ny, nz);
        vc.addVertex(mat, (float) x1, (float) y0, (float) z1).setColor(r, g, b, 1.0F).setUv(1.0F, 1.0F)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, ny, nz);
        vc.addVertex(mat, (float) x1, (float) y1, (float) z1).setColor(r, g, b, 1.0F).setUv(1.0F, 0.0F)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, ny, nz);
        vc.addVertex(mat, (float) x0, (float) y1, (float) z0).setColor(r, g, b, 1.0F).setUv(0.0F, 0.0F)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, ny, nz);
    }
}
'@

$maverickTorchModelJava = @'
package com.example.breachable;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.*;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

public final class MaverickTorchModel extends Model {

    public static final ResourceLocation TEXTURE =
            ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "textures/entity/maverick_torch_3d.png");
    public static final ModelLayerLocation LAYER =
            new ModelLayerLocation(ResourceLocation.fromNamespaceAndPath(Breachable.MOD_ID, "maverick_torch_3d"), "main");

    private final ModelPart root;
    private final ModelPart valveWheel;
    private final ModelPart flameJet;

    public MaverickTorchModel(ModelPart root) {
        super(RenderType::entityCutoutNoCull);
        this.root = root;
        this.valveWheel = root.getChild("valve_wheel");
        this.flameJet = root.getChild("flame_jet");
    }

    public static LayerDefinition createBodyLayer() {
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition part = mesh.getRoot();

        part.addOrReplaceChild("tank",
                CubeListBuilder.create()
                        .texOffs(2, 2).addBox(-2.2F, 0.0F, -2.2F, 4.4F, 9.0F, 4.4F, CubeDeformation.NONE)
                        .texOffs(2, 2).addBox(-2.5F, 0.8F, -1.5F, 5.0F, 7.4F, 3.0F, CubeDeformation.NONE)
                        .texOffs(2, 2).addBox(-1.5F, 0.8F, -2.5F, 3.0F, 7.4F, 5.0F, CubeDeformation.NONE)
                        .texOffs(4, 34).addBox(-2.3F, 8.8F, -2.3F, 4.6F, 1.0F, 4.6F, CubeDeformation.NONE)
                        .texOffs(4, 34).addBox(-1.8F, -1.0F, -1.8F, 3.6F, 1.2F, 3.6F, CubeDeformation.NONE),
                PartPose.ZERO);

        part.addOrReplaceChild("regulator_and_barrel",
                CubeListBuilder.create()
                        .texOffs(34, 2).addBox(-1.6F, -3.2F, -1.8F, 3.2F, 2.4F, 3.8F, CubeDeformation.NONE)
                        .texOffs(2, 34).addBox(-1.1F, -2.4F, 2.0F, 2.2F, 7.2F, 1.8F, CubeDeformation.NONE)
                        .texOffs(34, 34).addBox(-0.6F, -0.4F, 1.1F, 1.2F, 2.0F, 1.1F, CubeDeformation.NONE)
                        .texOffs(2, 34).addBox(-0.9F, -2.6F, -8.8F, 1.8F, 1.6F, 7.2F, CubeDeformation.NONE)
                        .texOffs(4, 36).addBox(-1.2F, -2.9F, -6.2F, 2.4F, 2.2F, 3.4F, CubeDeformation.NONE)
                        .texOffs(34, 4).addBox(-1.1F, -2.8F, -10.8F, 2.2F, 2.0F, 2.2F, CubeDeformation.NONE)
                        .texOffs(34, 4).addBox(-0.7F, -2.4F, -12.0F, 1.4F, 1.2F, 1.3F, CubeDeformation.NONE),
                PartPose.ZERO);

        part.addOrReplaceChild("valve_wheel",
                CubeListBuilder.create()
                        .texOffs(34, 34).addBox(-0.6F, -0.4F, -0.4F, 1.0F, 0.8F, 0.8F, CubeDeformation.NONE)
                        .texOffs(34, 34).addBox(0.3F, -1.4F, -1.4F, 0.7F, 2.8F, 2.8F, CubeDeformation.NONE),
                PartPose.offset(1.6F, -2.0F, 0.1F));

        part.addOrReplaceChild("flame_jet",
                CubeListBuilder.create()
                        .texOffs(50, 34).addBox(-0.55F, -0.55F, -4.4F, 1.1F, 1.1F, 4.4F, CubeDeformation.NONE)
                        .texOffs(50, 50).addBox(-0.30F, -0.30F, -6.2F, 0.6F, 0.6F, 6.2F, CubeDeformation.NONE),
                PartPose.offset(0.0F, -1.8F, -12.0F));

        return LayerDefinition.create(mesh, 64, 64);
    }

    public void setupAnim(boolean firing, float timeSec) {
        this.flameJet.visible = firing;
        if (firing) {
            float flicker = 0.88F + 0.24F * Mth.sin(timeSec * 38.0F);
            this.flameJet.zScale = flicker;
            this.valveWheel.xRot = timeSec * 4.5F;
        } else {
            this.valveWheel.xRot = 0.0F;
        }
    }

    @Override
    public void renderToBuffer(PoseStack poseStack, VertexConsumer buffer, int packedLight, int packedOverlay, int color) {
        this.root.render(poseStack, buffer, packedLight, packedOverlay, color);
    }
}
'@

$denariPatch = @'
// In GadgetLaserClientRenderer.java die Methode DenariPodModel.createBodyLayer() hiermit ersetzen:
public static LayerDefinition createBodyLayer() {
    MeshDefinition mesh = new MeshDefinition();
    PartDefinition part = mesh.getRoot();

    part.addOrReplaceChild("base",
            CubeListBuilder.create()
                    .texOffs(2, 2).addBox(-2.2F, -1.2F, -2.2F, 4.4F, 1.2F, 4.4F, CubeDeformation.NONE)
                    .texOffs(2, 2).addBox(-2.6F, -1.0F, -1.5F, 5.2F, 1.0F, 3.0F, CubeDeformation.NONE)
                    .texOffs(2, 2).addBox(-1.5F, -1.0F, -2.6F, 3.0F, 1.0F, 5.2F, CubeDeformation.NONE)
                    .texOffs(2, 2).addBox(-1.7F, -1.8F, -1.7F, 3.4F, 0.7F, 3.4F, CubeDeformation.NONE)
                    .texOffs(34, 2).addBox(-2.9F, -0.6F, -2.9F, 1.1F, 0.6F, 1.1F, CubeDeformation.NONE)
                    .texOffs(34, 2).addBox(1.8F, -0.6F, -2.9F, 1.1F, 0.6F, 1.1F, CubeDeformation.NONE)
                    .texOffs(34, 2).addBox(-2.9F, -0.6F, 1.8F, 1.1F, 0.6F, 1.1F, CubeDeformation.NONE)
                    .texOffs(34, 2).addBox(1.8F, -0.6F, 1.8F, 1.1F, 0.6F, 1.1F, CubeDeformation.NONE),
            PartPose.ZERO);

    part.addOrReplaceChild("lens_on",
            CubeListBuilder.create()
                    .texOffs(4, 36).addBox(-1.2F, -2.5F, -1.2F, 2.4F, 0.8F, 2.4F, CubeDeformation.NONE)
                    .texOffs(6, 38).addBox(-0.75F, -3.0F, -0.75F, 1.5F, 0.6F, 1.5F, CubeDeformation.NONE),
            PartPose.ZERO);

    part.addOrReplaceChild("lens_off",
            CubeListBuilder.create()
                    .texOffs(36, 36).addBox(-1.2F, -2.5F, -1.2F, 2.4F, 0.8F, 2.4F, CubeDeformation.NONE)
                    .texOffs(38, 38).addBox(-0.75F, -3.0F, -0.75F, 1.5F, 0.6F, 1.5F, CubeDeformation.NONE),
            PartPose.ZERO);

    return LayerDefinition.create(mesh, 64, 64);
}
'@

Write-TextFile "src\main\java\com\example\breachable\ReinforcementBlock.java" $reinforcementBlockJava
Write-TextFile "src\main\java\com\example\breachable\R6DeployAnimHelper.java" $r6DeployAnimHelperJava
Write-TextFile "src\main\java\com\example\breachable\MaverickTorchModel.java" $maverickTorchModelJava
Write-TextFile "PATCH_DenariPodModel.txt" $denariPatch

# --- 2. JSON-Daten & Blockstates ---
Write-TextFile "src\main\resources\data\chiselsandbits\tags\block\forced.json" @'
{
  "replace": false,
  "values": [
    "breachable:reinforced_wall"
  ]
}
'@

Write-TextFile "src\main\resources\assets\breachable\blockstates\reinforced_wall.json" @'
{
  "variants": {
    "section=bottom": { "model": "breachable:block/reinforced_wall_bottom" },
    "section=middle": { "model": "breachable:block/reinforced_wall_middle" },
    "section=top":    { "model": "breachable:block/reinforced_wall_top" }
  }
}
'@

foreach ($sec in @("bottom", "middle", "top")) {
    Write-TextFile "src\main\resources\assets\breachable\models\block\reinforced_wall_$sec.json" @"
{
  "parent": "minecraft:block/cube_all",
  "textures": {
    "all": "breachable:block/reinforced_wall_$sec"
  }
}
"@
}

# --- 3. Alle 6 voll deckenden PNG-Texturen (Alpha=255 -> keine Cutout-Löcher) ---
Save-Png "src\main\resources\assets\breachable\textures\entity\reinforcement_solid.png" 16 16 {
    param($x, $y) @(255, 255, 255)
}

Save-Png "src\main\resources\assets\breachable\textures\entity\maverick_torch_3d.png" 64 64 {
    param($x, $y)
    if ($y -lt 32) {
        if ($x -lt 32) {
            $stripe = if ($y -ge 14 -and $y -le 16) { 14 } else { 0 }
            $shade = (($x -bxor $y) -band 3) * 3
            return @((28 + $shade + $stripe), (68 + $shade + $stripe), (128 + $shade))
        } else {
            $shade = (($x + $y) -band 3) * 4
            return @((182 + $shade), (142 + $shade), (54 + [int]($shade / 2)))
        }
    } else {
        if ($x -lt 32) {
            $rib = if (($y % 4) -eq 0) { 12 } else { 0 }
            return @((42 + $rib), (46 + $rib), (52 + $rib))
        } elseif ($x -lt 48) {
            $shade = ($x -band 3) * 4
            return @((188 + $shade), (36 + [int]($shade / 2)), (32 + [int]($shade / 2)))
        } else {
            if ($y -lt 48) { return @(120, 225, 255) } else { return @(235, 250, 255) }
        }
    }
}

Save-Png "src\main\resources\assets\breachable\textures\entity\denari_connector_3d.png" 64 64 {
    param($x, $y)
    if ($y -lt 32) {
        if ($x -lt 32) {
            $panel = if (($x % 8) -eq 0 -or ($y % 8) -eq 0) { 10 } else { 0 }
            return @((62 + $panel), (66 + $panel), (74 + $panel))
        } else {
            return @(30, 32, 36)
        }
    } else {
        if ($x -lt 32) {
            $dx = $x - 16; $dy = $y - 48
            $glow = if (($dx * $dx + $dy * $dy) -lt 64) { 20 } else { 0 }
            return @((235 + $glow), (148 + $glow), (24 + $glow))
        } else {
            return @(78, 34, 28)
        }
    }
}

foreach ($sec in @("bottom", "middle", "top")) {
    Save-Png "src\main\resources\assets\breachable\textures\block\reinforced_wall_$sec.png" 16 16 {
        param($x, $y)
        $wave = $y % 4
        $delta = if ($wave -eq 1) { 14 } elseif ($wave -eq 3) { -8 } else { 0 }
        $base = 52 + $delta
        $wear = if ((($x * 7 + $y * 13) % 19) -eq 0) { 18 } else { 0 }
        $r = $base + $wear; $g = $base + 4 + $wear; $b = $base + 9 + $wear

        if ($sec -eq "top" -and $y -lt 5) {
            if (($y -eq 1 -or $y -eq 2) -and $x -ge 5 -and $x -le 10) { return @(108, 86, 68) }
            if ((($x * 5 + $y * 11) % 17) -eq 0) { return @(78, 82, 88) }
            return @(156, 52, 46)
        }
        if ($sec -eq "middle" -and $y -ge 6 -and $y -le 9) {
            if ($x -ge 6 -and $x -le 9 -and $y -ge 7 -and $y -le 8) { return @(176, 152, 82) }
            if ($x -lt 12) { return @(88, 102, 78) }
            return @(168, 48, 42)
        }
        if ($sec -eq "bottom" -and ($y -eq 3 -or $y -eq 4 -or $y -eq 11 -or $y -eq 12) -and (($x % 5) -ge 1 -and ($x % 5) -le 3)) {
            return @(148, 46, 42)
        }
        return @($r, $g, $b)
    }
}

# --- 4. ZIP erzeugen ---
$zipOut = Join-Path (Get-Location).Path "breachable_reinforcement_rework.zip"
if (Test-Path $zipOut) { Remove-Item $zipOut -Force }
[System.IO.Compression.ZipFile]::CreateFromDirectory($stage, $zipOut)
Remove-Item $stage -Recurse -Force

Write-Host "Fertig erstellt: $zipOut"