package cn.kycraft.kuayue.provisions.block;

/**
 * 可直接食用的干泡面方块，冲泡逻辑在物品侧
 * ({@link cn.kycraft.kuayue.provisions.item.DriedInstantNoodlesBlockItem})。
 */
public class DriedInstantNoodlesBlock extends PlacementFoodBlock {

    public DriedInstantNoodlesBlock(Properties properties, FoodType foodType) {
        super(properties, foodType);
    }
}
