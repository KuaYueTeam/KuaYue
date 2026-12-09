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

    private static final UUID OWNER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID OTHER_PLAYER_ID = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final UUID TRAIN_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID OTHER_TRAIN_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");

    private static PlayerContext validOwner() {
        return new PlayerContext(
                OWNER_ID,
                true,
                false,
                true,
                false,
                true,
                Level.OVERWORLD,
                5.5
        );
    }

    private static TrainSnapshot threeCarriageTrain(UUID ownerId) {
        return new TrainSnapshot(TRAIN_ID, ownerId, false, 3);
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
    void validDivideAndHeightUpdateSucceedForOwnerOperatorAndUnownedTrain() {
        AimedCarriageHit hit = aimedTrailingEnd(0, 3.0);
        TrainSnapshot ownedTrain = threeCarriageTrain(OWNER_ID);

        ValidatedDivide divide = CouplingInteractionValidator.validateDivideRequest(
                validOwner(), hit, ownedTrain, TRAIN_ID, 0
        );
        assertNotNull(divide);
        assertEquals(TRAIN_ID, divide.trainId());
        assertEquals(0, divide.splitIndex());

        ValidatedHeightUpdate height = CouplingInteractionValidator.validateHeightUpdate(
                validOwner(), hit, ownedTrain, TRAIN_ID, 0, 0.75f
        );
        assertNotNull(height);
        assertEquals(TRAIN_ID, height.trainId());
        assertEquals(0, height.carriageIndex());
        assertEquals(0.75f, height.clampedOffset(), 1e-6f);

        // Operator can operate another player's train
        PlayerContext operator = new PlayerContext(
                OTHER_PLAYER_ID, true, false, true, true, true, Level.OVERWORLD, 5.5
        );
        assertNotNull(CouplingInteractionValidator.validateDivideRequest(operator, hit, ownedTrain, TRAIN_ID, 0));
        assertNotNull(CouplingInteractionValidator.validateHeightUpdate(operator, hit, ownedTrain, TRAIN_ID, 0, -0.8f));

        // Any player with mayBuild can operate an unowned train
        PlayerContext regularOther = new PlayerContext(
                OTHER_PLAYER_ID, true, false, true, false, true, Level.OVERWORLD, 5.5
        );
        TrainSnapshot unownedTrain = threeCarriageTrain(null);
        assertNotNull(CouplingInteractionValidator.validateDivideRequest(regularOther, hit, unownedTrain, TRAIN_ID, 0));
        assertNotNull(CouplingInteractionValidator.validateHeightUpdate(regularOther, hit, unownedTrain, TRAIN_ID, 0, 0.5f));
    }

    @Test
    void rejectsRemotePlayersOutOfInteractionRange() {
        PlayerContext player = validOwner();
        TrainSnapshot train = threeCarriageTrain(OWNER_ID);
        AimedCarriageHit farHit = aimedTrailingEnd(0, 12.0);

        assertNull(CouplingInteractionValidator.validateDivideRequest(player, farHit, train, TRAIN_ID, 0));
        assertNull(CouplingInteractionValidator.validateHeightUpdate(player, farHit, train, TRAIN_ID, 0, 0.2f));

        // No aimed hit at all (player not looking at any carriage)
        assertNull(CouplingInteractionValidator.validateDivideRequest(player, null, train, TRAIN_ID, 0));
        assertNull(CouplingInteractionValidator.validateHeightUpdate(player, null, train, TRAIN_ID, 0, 0.2f));
    }

    @Test
    void rejectsInvalidOrMismatchedTrainUuids() {
        PlayerContext player = validOwner();
        AimedCarriageHit hit = aimedTrailingEnd(0, 2.5);
        TrainSnapshot train = threeCarriageTrain(OWNER_ID);

        assertNull(CouplingInteractionValidator.validateDivideRequest(player, hit, train, null, 0));
        assertNull(CouplingInteractionValidator.validateDivideRequest(player, hit, train, OTHER_TRAIN_ID, 0));
        assertNull(CouplingInteractionValidator.validateDivideRequest(player, hit, null, TRAIN_ID, 0));

        assertNull(CouplingInteractionValidator.validateHeightUpdate(player, hit, train, null, 0, 0.1f));
        assertNull(CouplingInteractionValidator.validateHeightUpdate(player, hit, train, OTHER_TRAIN_ID, 0, 0.1f));
        assertNull(CouplingInteractionValidator.validateHeightUpdate(player, hit, null, TRAIN_ID, 0, 0.1f));
    }

    @Test
    void rejectsOutOfRangeIndices() {
        PlayerContext player = validOwner();
        TrainSnapshot train = threeCarriageTrain(OWNER_ID);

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
        PlayerContext overworldPlayer = validOwner();
        TrainSnapshot train = threeCarriageTrain(OWNER_ID);
        AimedCarriageHit netherHit = new AimedCarriageHit(
                TRAIN_ID, 0, Level.NETHER, 2.0, new BlockPos(0, 0, 2), Direction.SOUTH
        );

        assertNull(CouplingInteractionValidator.validateDivideRequest(overworldPlayer, netherHit, train, TRAIN_ID, 0));
        assertNull(CouplingInteractionValidator.validateHeightUpdate(overworldPlayer, netherHit, train, TRAIN_ID, 0, 0.25f));
    }

    @Test
    void rejectsMissingWrench() {
        PlayerContext noWrench = new PlayerContext(
                OWNER_ID, true, false, true, false, false, Level.OVERWORLD, 5.5
        );
        AimedCarriageHit hit = aimedTrailingEnd(0, 2.0);
        TrainSnapshot train = threeCarriageTrain(OWNER_ID);

        assertNull(CouplingInteractionValidator.validateDivideRequest(noWrench, hit, train, TRAIN_ID, 0));
        assertNull(CouplingInteractionValidator.validateHeightUpdate(noWrench, hit, train, TRAIN_ID, 0, 0.25f));
    }

    @Test
    void rejectsIncorrectCouplersAndMismatchedCarriageIntent() {
        PlayerContext player = validOwner();
        TrainSnapshot train = threeCarriageTrain(OWNER_ID);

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
    void rejectsUnauthorizedSpectatorAdventureAndNonOwnerPlayers() {
        AimedCarriageHit hit = aimedTrailingEnd(0, 2.0);
        TrainSnapshot ownedTrain = threeCarriageTrain(OWNER_ID);

        // Spectator
        PlayerContext spectator = new PlayerContext(
                OWNER_ID, true, true, true, true, true, Level.OVERWORLD, 5.5
        );
        assertNull(CouplingInteractionValidator.validateDivideRequest(spectator, hit, ownedTrain, TRAIN_ID, 0));
        assertNull(CouplingInteractionValidator.validateHeightUpdate(spectator, hit, ownedTrain, TRAIN_ID, 0, 0.2f));

        // Adventure mode (mayBuild == false)
        PlayerContext adventure = new PlayerContext(
                OWNER_ID, true, false, false, false, true, Level.OVERWORLD, 5.5
        );
        assertNull(CouplingInteractionValidator.validateDivideRequest(adventure, hit, ownedTrain, TRAIN_ID, 0));
        assertNull(CouplingInteractionValidator.validateHeightUpdate(adventure, hit, ownedTrain, TRAIN_ID, 0, 0.2f));

        // Non-owner without operator permission
        PlayerContext unauthorized = new PlayerContext(
                OTHER_PLAYER_ID, true, false, true, false, true, Level.OVERWORLD, 5.5
        );
        assertNull(CouplingInteractionValidator.validateDivideRequest(unauthorized, hit, ownedTrain, TRAIN_ID, 0));
        assertNull(CouplingInteractionValidator.validateHeightUpdate(unauthorized, hit, ownedTrain, TRAIN_ID, 0, 0.2f));
    }

    @Test
    void alignsClientAndServerHeightLimitsAndRejectsNonFiniteValues() {
        assertEquals(-1.0f, CouplingInteractionValidator.MIN_HEIGHT_OFFSET, 1e-6f);
        assertEquals(1.0f, CouplingInteractionValidator.MAX_HEIGHT_OFFSET, 1e-6f);
        assertEquals(CouplingInteractionValidator.MIN_HEIGHT_OFFSET, CarriageHeightScreen.MIN_OFFSET, 1e-6f);
        assertEquals(CouplingInteractionValidator.MAX_HEIGHT_OFFSET, CarriageHeightScreen.MAX_OFFSET, 1e-6f);

        PlayerContext player = validOwner();
        AimedCarriageHit hit = aimedTrailingEnd(0, 2.0);
        TrainSnapshot train = threeCarriageTrain(OWNER_ID);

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
