package cn.kycraft.kuayue.coupling;

import cn.kycraft.kuayue.coupling.client.CarriageHeightScreen;
import cn.kycraft.kuayue.coupling.network.CouplingInteractionValidator;
import cn.kycraft.kuayue.coupling.network.CouplingInteractionValidator.AimedCarriageHit;
import cn.kycraft.kuayue.coupling.network.CouplingInteractionValidator.PlayerContext;
import cn.kycraft.kuayue.coupling.network.CouplingInteractionValidator.TrainSnapshot;
import cn.kycraft.kuayue.coupling.network.CouplingInteractionValidator.ValidatedDivide;
import cn.kycraft.kuayue.coupling.network.CouplingInteractionValidator.ValidatedHeightUpdate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CouplingInteractionSecurityTest {

    private static final UUID PLAYER_A = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID PLAYER_B = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final UUID TRAIN_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID OTHER_TRAIN_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");

    private static PlayerContext validPlayer(UUID id) {
        return new PlayerContext(
                id,
                true,
                false,
                true,
                Level.OVERWORLD,
                5.5
        );
    }

    private static TrainSnapshot threeCarriageTrain() {
        return new TrainSnapshot(TRAIN_ID, false, 3);
    }

    /**
     * Assembly direction SOUTH (+Z):
     * - localPos Z < 0 => isLeading = true  (splitIndex = carriageIndex - 1)
     * - localPos Z > 0 => isLeading = false (splitIndex = carriageIndex)
     */
    private static AimedCarriageHit aimedTrailingEnd(int carriageIndex, double distance) {
        return new AimedCarriageHit(
                TRAIN_ID,
                carriageIndex,
                Level.OVERWORLD,
                distance,
                new BlockPos(0, 0, 2),
                Direction.SOUTH
        );
    }

    private static AimedCarriageHit aimedLeadingEnd(int carriageIndex, double distance) {
        return new AimedCarriageHit(
                TRAIN_ID,
                carriageIndex,
                Level.OVERWORLD,
                distance,
                new BlockPos(0, 0, -2),
                Direction.SOUTH
        );
    }

    @Test
    void validDivideAndHeightUpdateSucceedForAnyAliveNonSpectatorWrenchPlayer() {
        AimedCarriageHit hit = aimedTrailingEnd(0, 3.0);
        TrainSnapshot train = threeCarriageTrain();

        for (UUID playerId : new UUID[]{PLAYER_A, PLAYER_B}) {
            ValidatedDivide divide = CouplingInteractionValidator.validateDivideRequest(
                    validPlayer(playerId), hit, train, TRAIN_ID, 0
            );
            assertNotNull(divide);
            assertEquals(TRAIN_ID, divide.trainId());
            assertEquals(0, divide.splitIndex());

            ValidatedHeightUpdate height = CouplingInteractionValidator.validateHeightUpdate(
                    validPlayer(playerId), hit, train, TRAIN_ID, 0, 0.75f
            );
            assertNotNull(height);
            assertEquals(TRAIN_ID, height.trainId());
            assertEquals(0, height.carriageIndex());
            assertEquals(0.75f, height.clampedOffset(), 1e-6f);
        }
    }

    @Test
    void rejectsRemotePlayersOutOfInteractionRange() {
        PlayerContext player = validPlayer(PLAYER_A);
        TrainSnapshot train = threeCarriageTrain();
        AimedCarriageHit farHit = aimedTrailingEnd(0, 12.0);

        assertNull(CouplingInteractionValidator.validateDivideRequest(player, farHit, train, TRAIN_ID, 0));
        assertNull(CouplingInteractionValidator.validateHeightUpdate(player, farHit, train, TRAIN_ID, 0, 0.2f));

        // No aimed hit at all (player not looking at any carriage)
        assertNull(CouplingInteractionValidator.validateDivideRequest(player, null, train, TRAIN_ID, 0));
        assertNull(CouplingInteractionValidator.validateHeightUpdate(player, null, train, TRAIN_ID, 0, 0.2f));
    }

    @Test
    void rejectsInvalidOrMismatchedTrainUuidsAndDerailedTrains() {
        PlayerContext player = validPlayer(PLAYER_A);
        AimedCarriageHit hit = aimedTrailingEnd(0, 2.5);
        TrainSnapshot train = threeCarriageTrain();
        TrainSnapshot derailed = new TrainSnapshot(TRAIN_ID, true, 3);

        assertNull(CouplingInteractionValidator.validateDivideRequest(player, hit, train, null, 0));
        assertNull(CouplingInteractionValidator.validateDivideRequest(player, hit, train, OTHER_TRAIN_ID, 0));
        assertNull(CouplingInteractionValidator.validateDivideRequest(player, hit, null, TRAIN_ID, 0));
        assertNull(CouplingInteractionValidator.validateDivideRequest(player, hit, derailed, TRAIN_ID, 0));

        assertNull(CouplingInteractionValidator.validateHeightUpdate(player, hit, train, null, 0, 0.1f));
        assertNull(CouplingInteractionValidator.validateHeightUpdate(player, hit, train, OTHER_TRAIN_ID, 0, 0.1f));
        assertNull(CouplingInteractionValidator.validateHeightUpdate(player, hit, null, TRAIN_ID, 0, 0.1f));
        assertNull(CouplingInteractionValidator.validateHeightUpdate(player, hit, derailed, TRAIN_ID, 0, 0.1f));
    }

    @Test
    void rejectsOutOfRangeIndices() {
        PlayerContext player = validPlayer(PLAYER_A);
        TrainSnapshot train = threeCarriageTrain();

        AimedCarriageHit negativeCarriageHit = aimedTrailingEnd(-1, 2.0);
        AimedCarriageHit overflowCarriageHit = aimedTrailingEnd(3, 2.0);

        assertNull(CouplingInteractionValidator.validateDivideRequest(player, negativeCarriageHit, train, TRAIN_ID, -1));
        assertNull(CouplingInteractionValidator.validateDivideRequest(player, overflowCarriageHit, train, TRAIN_ID, 3));
        assertNull(CouplingInteractionValidator.validateHeightUpdate(player, negativeCarriageHit, train, TRAIN_ID, -1, 0.1f));
        assertNull(CouplingInteractionValidator.validateHeightUpdate(player, overflowCarriageHit, train, TRAIN_ID, 3, 0.1f));

        // Valid aimed carriage, but out-of-range payload index
        AimedCarriageHit validHit = aimedTrailingEnd(0, 2.0);
        assertNull(CouplingInteractionValidator.validateDivideRequest(player, validHit, train, TRAIN_ID, -1));
        assertNull(CouplingInteractionValidator.validateDivideRequest(player, validHit, train, TRAIN_ID, 2));
        assertNull(CouplingInteractionValidator.validateHeightUpdate(player, validHit, train, TRAIN_ID, -1, 0.1f));
        assertNull(CouplingInteractionValidator.validateHeightUpdate(player, validHit, train, TRAIN_ID, 99, 0.1f));
    }

    @Test
    void rejectsCrossDimensionTargets() {
        PlayerContext overworldPlayer = validPlayer(PLAYER_A);
        TrainSnapshot train = threeCarriageTrain();
        AimedCarriageHit netherHit = new AimedCarriageHit(
                TRAIN_ID, 0, Level.NETHER, 2.0, new BlockPos(0, 0, 2), Direction.SOUTH
        );

        assertNull(CouplingInteractionValidator.validateDivideRequest(overworldPlayer, netherHit, train, TRAIN_ID, 0));
        assertNull(CouplingInteractionValidator.validateHeightUpdate(overworldPlayer, netherHit, train, TRAIN_ID, 0, 0.25f));
    }

    @Test
    void rejectsMissingWrench() {
        PlayerContext noWrench = new PlayerContext(
                PLAYER_A, true, false, false, Level.OVERWORLD, 5.5
        );
        AimedCarriageHit hit = aimedTrailingEnd(0, 2.0);
        TrainSnapshot train = threeCarriageTrain();

        assertNull(CouplingInteractionValidator.validateDivideRequest(noWrench, hit, train, TRAIN_ID, 0));
        assertNull(CouplingInteractionValidator.validateHeightUpdate(noWrench, hit, train, TRAIN_ID, 0, 0.25f));
    }

    @Test
    void rejectsIncorrectCouplersAndMismatchedCarriageIntent() {
        PlayerContext player = validPlayer(PLAYER_A);
        TrainSnapshot train = threeCarriageTrain();

        // Leading end of first carriage cannot be divided
        AimedCarriageHit frontEndHit = aimedLeadingEnd(0, 2.0);
        assertNull(CouplingInteractionValidator.validateDivideRequest(player, frontEndHit, train, TRAIN_ID, 0));

        // Trailing end of last carriage cannot be divided
        AimedCarriageHit backEndHit = aimedTrailingEnd(2, 2.0);
        assertNull(CouplingInteractionValidator.validateDivideRequest(player, backEndHit, train, TRAIN_ID, 1));

        // Aiming at coupler 0 (trailing end of carriage 0) while payload claims splitIndex 1
        AimedCarriageHit coupler0Hit = aimedTrailingEnd(0, 2.0);
        assertNull(CouplingInteractionValidator.validateDivideRequest(player, coupler0Hit, train, TRAIN_ID, 1));

        // Aiming at carriage 0 while height payload targets carriage 1
        assertNull(CouplingInteractionValidator.validateHeightUpdate(player, coupler0Hit, train, TRAIN_ID, 1, 0.2f));
    }

    @Test
    void rejectsSpectatorAndDeadPlayers() {
        AimedCarriageHit hit = aimedTrailingEnd(0, 2.0);
        TrainSnapshot train = threeCarriageTrain();

        PlayerContext spectator = new PlayerContext(
                PLAYER_A, true, true, true, Level.OVERWORLD, 5.5
        );
        assertNull(CouplingInteractionValidator.validateDivideRequest(spectator, hit, train, TRAIN_ID, 0));
        assertNull(CouplingInteractionValidator.validateHeightUpdate(spectator, hit, train, TRAIN_ID, 0, 0.2f));

        PlayerContext dead = new PlayerContext(
                PLAYER_A, false, false, true, Level.OVERWORLD, 5.5
        );
        assertNull(CouplingInteractionValidator.validateDivideRequest(dead, hit, train, TRAIN_ID, 0));
        assertNull(CouplingInteractionValidator.validateHeightUpdate(dead, hit, train, TRAIN_ID, 0, 0.2f));
    }

    @Test
    void alignsClientAndServerHeightLimitsAndRejectsNonFiniteValues() {
        assertEquals(-1.0f, CouplingInteractionValidator.MIN_HEIGHT_OFFSET, 1e-6f);
        assertEquals(1.0f, CouplingInteractionValidator.MAX_HEIGHT_OFFSET, 1e-6f);
        assertEquals(CouplingInteractionValidator.MIN_HEIGHT_OFFSET, CarriageHeightScreen.MIN_OFFSET, 1e-6f);
        assertEquals(CouplingInteractionValidator.MAX_HEIGHT_OFFSET, CarriageHeightScreen.MAX_OFFSET, 1e-6f);

        PlayerContext player = validPlayer(PLAYER_A);
        AimedCarriageHit hit = aimedTrailingEnd(0, 2.0);
        TrainSnapshot train = threeCarriageTrain();

        ValidatedHeightUpdate high = CouplingInteractionValidator.validateHeightUpdate(
                player, hit, train, TRAIN_ID, 0, 2.5f
        );
        assertNotNull(high);
        assertEquals(1.0f, high.clampedOffset(), 1e-6f);

        ValidatedHeightUpdate low = CouplingInteractionValidator.validateHeightUpdate(
                player, hit, train, TRAIN_ID, 0, -2.5f
        );
        assertNotNull(low);
        assertEquals(-1.0f, low.clampedOffset(), 1e-6f);

        assertNull(CouplingInteractionValidator.validateHeightUpdate(player, hit, train, TRAIN_ID, 0, Float.NaN));
        assertNull(CouplingInteractionValidator.validateHeightUpdate(player, hit, train, TRAIN_ID, 0, Float.POSITIVE_INFINITY));
        assertNull(CouplingInteractionValidator.validateHeightUpdate(player, hit, train, TRAIN_ID, 0, Float.NEGATIVE_INFINITY));
    }
}
