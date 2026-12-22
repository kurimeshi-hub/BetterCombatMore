package com.kurimeshi.bcmore;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.TagKey;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.ModConfigSpec;

import java.util.List;
import java.util.function.Predicate;

public final class bcmoreconfig {
    public enum dodgemode { ROLL, STEP, TELEPORT }

    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.EnumValue<dodgemode> DEFAULT_DODGE_MODE;
    public static final ModConfigSpec.BooleanValue ENABLE_PARRY;
    public static final ModConfigSpec.BooleanValue ENABLE_ROLL;
    public static final ModConfigSpec.BooleanValue DEBUG_PARRY;

    // ---- タグ付け(config から、アイテム・ダメージタイプを指定する) ----
    // 書き方: "minecraft:diamond_sword"(個別のID) / "#c:tools/melee_weapon"(タグ。先頭に # を付ける)
    public static final ModConfigSpec.ConfigValue<List<? extends String>> NOT_PARRYABLE_ITEMS;
    public static final ModConfigSpec.ConfigValue<List<? extends String>> PARRY_DISABLED_ITEMS;
    public static final ModConfigSpec.ConfigValue<List<? extends String>> NOT_PARRYABLE_DAMAGE_TYPES;
    public static final ModConfigSpec.ConfigValue<List<? extends String>> SPARK_ITEMS;
    public static final ModConfigSpec.ConfigValue<List<? extends String>> NO_SPARK_ITEMS;

    private static final Predicate<Object> ENTRY = o -> o instanceof String s && !s.isBlank();

    private static ModConfigSpec.ConfigValue<List<? extends String>> list(ModConfigSpec.Builder b, String path,
                                                                          String comment, List<String> defaults) {
        return b.comment(comment).defineListAllowEmpty(path, defaults, () -> "", ENTRY);
    }

    private static ModConfigSpec.ConfigValue<List<? extends String>> list(ModConfigSpec.Builder b, String path, String comment) {
        return list(b, path, comment, List.of());
    }

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        b.push("dodge");
        DEFAULT_DODGE_MODE = b
                .comment("Initial evasion types (ROLL / STEP / TELEPORT)")
                .defineEnum("defaultDodgeMode", dodgemode.ROLL);
        b.pop();

        b.push("features");
        ENABLE_PARRY = b
                .comment("Enable parry (false: key, gauge and effects are all disabled)")
                .define("enableParry", true);
        ENABLE_ROLL = b
                .comment("Enable dodge (roll / step / teleport) (false: key and gauge are disabled)")
                .define("enableRoll", true);
        DEBUG_PARRY = b
                .comment("Log the parry check (attacker, held item, damage type, tags) to latest.log while testing")
                .define("debugParry", false);
        b.pop();

        b.push("tags");
        NOT_PARRYABLE_ITEMS = list(b, "notParryableItems",
                "Attacks from mobs/players holding these items cannot be parried. Item id or #tag. e.g. [\"minecraft:mace\", \"#c:tools/mace\"]");
        PARRY_DISABLED_ITEMS = list(b, "parryDisabledItems",
                "The player cannot parry while holding these items in the main hand. Item id or #tag. e.g. [\"minecraft:nether_star\"]");
        NOT_PARRYABLE_DAMAGE_TYPES = list(b, "notParryableDamageTypes",
                "These damage types cannot be parried. Damage type id or #tag. e.g. [\"minecraft:explosion\"]");
        SPARK_ITEMS = list(b, "sparkItems",
                "Items that produce sparks (streak) and the metal parry sound. Item id or #tag. Tools and weapons by default",
                List.of("#c:tools", "#c:tools/melee_weapon", "#c:tools/spear", "#c:tools/mace", "minecraft:mace", "#minecraft:spears", "#minecraft:swords", "#minecraft:axes", "#minecraft:pickaxes", "#minecraft:shovels", "#minecraft:hoes", "minecraft:trident"));
        NO_SPARK_ITEMS = list(b, "noSparkItems",
                "Items that never produce sparks (checked before sparkItems). Item id or #tag. Wooden tools by default",
                List.of("minecraft:wooden_sword", "minecraft:wooden_axe", "minecraft:wooden_pickaxe", "minecraft:wooden_shovel", "minecraft:wooden_hoe", "minecraft:wooden_spear"));
        b.pop();
        SPEC = b.build();
    }

    private bcmoreconfig() {}

    /** stack が entries のどれか(ID または #タグ)に当てはまるか */
    public static boolean matchesItem(ItemStack stack, List<? extends String> entries) {
        if (stack.isEmpty() || entries.isEmpty()) return false;
        Identifier key = BuiltInRegistries.ITEM.getKey(stack.getItem());
        for (String e : entries) {
            if (e.startsWith("#")) {
                Identifier id = Identifier.tryParse(e.substring(1).trim());
                if (id != null && stack.is(TagKey.create(Registries.ITEM, id))) return true;
            } else {
                Identifier id = Identifier.tryParse(e.trim());
                if (id != null && id.equals(key)) return true;
            }
        }
        return false;
    }

    /** ダメージが entries のどれか(ダメージタイプのID または #タグ)に当てはまるか */
    public static boolean matchesDamage(DamageSource source, List<? extends String> entries) {
        if (entries.isEmpty()) return false;
        for (String e : entries) {
            if (e.startsWith("#")) {
                Identifier id = Identifier.tryParse(e.substring(1).trim());
                if (id != null && source.is(TagKey.create(Registries.DAMAGE_TYPE, id))) return true;
            } else {
                Identifier id = Identifier.tryParse(e.trim());
                if (id != null && source.is(ResourceKey.<DamageType>create(Registries.DAMAGE_TYPE, id))) return true;
            }
        }
        return false;
    }
}