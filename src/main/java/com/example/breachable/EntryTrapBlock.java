package com.example.breachable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Low-profile doorway/wall laser tripwire block.
 * FACING: points away from the supporting wall (defender side).
 * SIDE: 0 = center, 1 = CW edge, 2 = CCW edge.
 * STAGE: 0 = mount step 1, 1 = mount step 2, 2 = armed (stealth), 3 = EMP offline.
 */
public class EntryTrapBlock extends Block {
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final IntegerProperty SIDE = IntegerProperty.create("side", 0, 2);
    public static final IntegerProperty STAGE = IntegerProperty.create("stage", 0, 3);

    // [facingIndex: 0=N, 1=E, 2=S, 3=W][side: 0=center, 1=cw, 2=ccw]
    private static final VoxelShape[][] SHAPES = new VoxelShape[4][3];

    static {
        double[][] northBoxes = {
                {6.0, 3.0, 12.8, 10.0, 13.0, 16.0},
                {11.5, 3.0, 12.8, 15.5, 13.0, 16.0},
                {0.5, 3.0, 12.8, 4.5, 13.0, 16.0}
        };
        for (int side = 0; side < 3; side++) {
            double x1 = northBoxes[side][0];
            double y1 = northBoxes[side][1];
            double z1 = northBoxes[side][2];
            double x2 = northBoxes[side][3];
            double y2 = northBoxes[side][4];
            double z2 = northBoxes[side][5];

            SHAPES[0][side] = Block.box(x1, y1, z1, x2, y2, z2);
            SHAPES[1][side] = Block.box(16.0 - z2, y1, x1, 16.0 - z1, y2, x2);
            SHAPES[2][side] = Block.box(16.0 - x2, y1, 16.0 - z2, 16.0 - x1, y2, 16.0 - z1);
            SHAPES[3][side] = Block.box(z1, y1, 16.0 - x2, z2, y2, 16.0 - x1);
        }
    }

    public EntryTrapBlock(Properties properties) {
        super(properties);
        this.registerDefaultState(this.stateDefinition.any()
                .setValue(FACING, Direction.NORTH)
                .setValue(SIDE, 0)
                .setValue(STAGE, 0));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, SIDE, STAGE);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        int dirIdx = switch (state.getValue(FACING)) {
            case EAST -> 1;
            case SOUTH -> 2;
            case WEST -> 3;
            default -> 0;
        };
        return SHAPES[dirIdx][state.getValue(SIDE)];
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return getShape(state, level, pos, context);
    }

    @Override
    protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        Direction facing = state.getValue(FACING);
        BlockPos support = pos.relative(facing.getOpposite());
        return level.getBlockState(support).isFaceSturdy(level, support, facing);
    }

    @Override
    protected BlockState updateShape(
            BlockState state,
            Direction direction,
            BlockState neighborState,
            LevelAccessor level,
            BlockPos pos,
            BlockPos neighborPos
    ) {
        if (direction == state.getValue(FACING).getOpposite() && !state.canSurvive(level, pos)) {
            if (level instanceof ServerLevel serverLevel) {
                EntryTrapData.get(serverLevel).removeTrap(pos);
            }
            return Blocks.AIR.defaultBlockState();
        }
        return super.updateShape(state, direction, neighborState, level, pos, neighborPos);
    }

    @Override
    protected float getShadeBrightness(BlockState state, BlockGetter level, BlockPos pos) {
        return 1.0F;
    }

    @Override
    protected boolean propagatesSkylightDown(BlockState state, BlockGetter level, BlockPos pos) {
        return true;
    }
}
