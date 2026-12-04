package de.relics.distribution;

import java.util.*;
import static de.relics.distribution.DistributionPlanner.Family;

/** Pure biome routing. No names/temperature guesses and no family or palette rerolls. */
public record BiomeRules(Map<String,Rule> families) {
    public enum Mode { STANDARD, LANDSCAPES, CUSTOM }
    public record Rule(Mode mode,Set<String> selected) {
        public Rule {
            Objects.requireNonNull(mode);selected=Collections.unmodifiableSet(new TreeSet<>(selected));
            if(selected.size()>10000 || selected.stream().anyMatch(s->!s.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")))throw new IllegalArgumentException("Invalid biome ID");
        }
    }
    public static final BiomeRules STANDARD=new BiomeRules(Map.of());
    public static final BiomeRules LANDSCAPES=landscapes();
    private static BiomeRules landscapes() {
        var values=new TreeMap<String,Rule>();
        for(Family family:Family.values())if(family!=Family.EMPTY)values.put(family.id,new Rule(Mode.LANDSCAPES,Set.of()));
        return new BiomeRules(values);
    }
    public BiomeRules {
        var copy=new TreeMap<String,Rule>();families.forEach((key,value)->{
            if(Arrays.stream(Family.values()).noneMatch(f->f!=Family.EMPTY && f.id.equals(key)))throw new IllegalArgumentException("Unknown biome family");
            copy.put(key,Objects.requireNonNull(value));
        });families=Collections.unmodifiableMap(copy);
    }
    public Rule rule(Family family){return families.getOrDefault(family.id,new Rule(Mode.STANDARD,Set.of()));}
    public BiomeRules with(Family family,Rule rule){var values=new TreeMap<>(families);values.put(family.id,rule);return new BiomeRules(values);}
    public static Set<String> groups(String id,Set<String> tags) {
        return groups(id,tags,1);
    }
    public static Set<String> groups(String id,Set<String> tags,int revision) {
        var groups=new HashSet<String>();
        LANDSCAPE_TAGS.forEach((tag,group)->{if(tags.contains(tag))groups.add(group);});
        if(Set.of("minecraft:desert","minecraft:badlands","minecraft:wooded_badlands","minecraft:eroded_badlands","terralith:desert_spires","terralith:desert_canyon","terralith:gravel_desert","biomesoplenty:wasteland").contains(id))groups.add("desert");
        if(Set.of("minecraft:plains","minecraft:sunflower_plains","minecraft:meadow","terralith:blooming_valley","terralith:blooming_plateau","biomesoplenty:prairie").contains(id))groups.add("open");
        if(Set.of("minecraft:savanna","minecraft:savanna_plateau","terralith:steppe","biomesoplenty:scrubland","biomesoplenty:dryland").contains(id))groups.add("dry");
        if(Set.of("minecraft:stony_shore","minecraft:stony_peaks","minecraft:windswept_hills","minecraft:windswept_gravelly_hills","terralith:rocky_mountains").contains(id))groups.add("rocky");
        if(revision==DistributionSettings.TERRAIN_REVISION)
            REVISED_LANDSCAPE_TAGS.forEach((tag,group)->{if(tags.contains(tag))groups.add(group);});
        return Set.copyOf(groups);
    }
    private static final Map<String,String> LANDSCAPE_TAGS=landscapeTags();
    private static final Map<String,String> REVISED_LANDSCAPE_TAGS=Map.of(
            "c:is_tree/coniferous","forest","c:is_tree/deciduous","forest",
            "minecraft:is_taiga","forest","c:is_taiga","forest","c:is_dry/overworld","dry",
            "c:is_mountain/peak","rocky","c:is_mountain/slope","rocky");
    private static final Set<String> WATER_TAGS=Set.of("minecraft:is_ocean","minecraft:is_deep_ocean",
            "minecraft:is_river","c:is_ocean","c:is_deep_ocean","c:is_river","forge:is_ocean","forge:is_river");

    private static Map<String,String> landscapeTags() {
        var tags=new HashMap<String,String>();
        Map.of("desert",List.of("desert","badlands"),"forest",List.of("forest"),"open",List.of("plains","meadow"),
                "dry",List.of("savanna","dry"),"rocky",List.of("mountain","stony_shores")).forEach((group,names)->{
            for(String namespace:List.of("minecraft","c","forge"))
                for(String name:names)tags.put(namespace+":is_"+name,group);
        });
        return Map.copyOf(tags);
    }
    static boolean waterTag(String tag) {return WATER_TAGS.contains(tag);}
    public static boolean isRelevantTag(String tag) {
        return tag.startsWith("titan_relics:") || LANDSCAPE_TAGS.containsKey(tag)
                || REVISED_LANDSCAPE_TAGS.containsKey(tag) || waterTag(tag);
    }
    public String profile(Family family,String biome,Set<String> tags,List<String> standard) {
        return profile(family,biome,tags,standard,1);
    }
    public String profile(Family family,String biome,Set<String> tags,List<String> standard,int revision) {
        if(revision==DistributionSettings.TERRAIN_REVISION && tags.stream().anyMatch(BiomeRules::waterTag))return null;
        Rule rule=rule(family);Set<String> groups=groups(biome,tags,revision);
        if(rule.mode==Mode.STANDARD)return standardProfile(standard);
        if(rule.mode==Mode.CUSTOM && !rule.selected.contains(biome))return null;
        if(rule.mode==Mode.LANDSCAPES && standard.isEmpty()) {
            Set<String> allowed=switch(family){case OBELISK->Set.of("desert");case COLOSSUS,SKULL_2->Set.of("open","dry");
                case SKULL->Set.of("open","dry","desert","rocky");case TREE->Set.of("open","forest");
                case SMALL,TOWER->Set.of("open","forest","dry");default->Set.of();};
            if(Collections.disjoint(allowed,groups))return null;
        }
        String preferred=standardProfile(standard);if(preferred!=null)return preferred;
        if(family==Family.SKULL)return groups.contains("desert")?"titan_skull_sand":groups.contains("dry")?"titan_skull_dry":groups.contains("rocky")?"titan_skull_rock":"titan_skull";
        return family.id;
    }
    private static String standardProfile(List<String> profiles) {
        return profiles.stream().min(Comparator.naturalOrder()).orElse(null);
    }
}
