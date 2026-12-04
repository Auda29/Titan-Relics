package de.relics;

import com.google.gson.*;
import de.relics.distribution.*;
import java.nio.file.*;
import java.util.*;

/** Evidence is optional for exact matches, and legacy equivalence is tied to the saved hash. */
public final class WorldLoadCheckTests {
    private static int assertions;
    private static void check(boolean value){assertions++;if(!value)throw new AssertionError("World-load assertion "+assertions);}
    private static JsonObject signature() {
        return JsonParser.parseString("""
                {"templates":{"revision":6},
                 "generator":{"type":"minecraft:noise","biomes":"#titan_relics:colossus"},
                 "biomes":[{"id":"minecraft:plains","value":{"temperature":0.8,"features":[],"spawners":[],"effects":0}}],
                 "biomeTags":{"sereneseasons:tropical_biomes":["minecraft:plains"],
                   "titan_relics:colossus":["minecraft:plains"],"c:is_forest":["minecraft:plains"],"c:is_river":["minecraft:plains"],
                   "other:unknown":["minecraft:plains"],"other:structure":["minecraft:plains"]},
                 "structure/colossus":{"biomes":"#other:structure"}}
                """).getAsJsonObject();
    }
    private static String hash(JsonObject signature){return PlanningFingerprint.hash(signature);}
    public static void main(String[] args) throws Exception {
        Path root=Path.of(args[0]).resolve("world-load");
        var baseline=signature();var state=new DistributionJournal.State();
        var changed=baseline.deepCopy();
        changed.getAsJsonArray("biomes").get(0).getAsJsonObject().add("value",
                JsonParser.parseString("{\"features\":[1,2],\"spawners\":[3],\"effects\":4,\"temperature\":0.1}"));
        changed.getAsJsonObject("biomeTags").remove("sereneseasons:tropical_biomes");
        changed.getAsJsonObject("biomeTags").remove("other:unknown");
        var relevant=PlanningSignature.relevantProjection(baseline);
        check(!hash(baseline).equals(hash(changed)));
        check(hash(relevant).equals(hash(PlanningSignature.relevantProjection(changed))));
        check(relevant.getAsJsonArray("biomes").asList().equals(List.of(new JsonPrimitive("minecraft:plains"))));
        var empty=baseline.deepCopy();
        empty.getAsJsonObject("biomeTags").add("forge:is_desert",new JsonArray());
        empty.getAsJsonObject("biomeTags").add("other:structure",new JsonArray());
        var absent=empty.deepCopy();
        absent.getAsJsonObject("biomeTags").remove("forge:is_desert");
        absent.getAsJsonObject("biomeTags").remove("other:structure");
        check(BiomeRules.isRelevantTag("forge:is_desert"));
        check(!hash(empty).equals(hash(absent)));
        check(PlanningSignature.relevantProjection(empty).equals(PlanningSignature.relevantProjection(absent)));
        check(empty.getAsJsonObject("biomeTags").has("forge:is_desert"));

        state.fingerprint=hash(baseline);state.fingerprintFormat=1;
        Path file=root.resolve(PlanningProvenance.FILE);
        check(PlanningProvenance.compare(root,state,baseline)==PlanningProvenance.Match.EXACT);
        check(PlanningProvenance.compare(root,state,changed)==PlanningProvenance.Match.DIFFERENT);
        check(Files.notExists(file));
        PlanningProvenance.remember(root,state,baseline);String original=Files.readString(file);
        check(PlanningProvenance.compare(root,state,changed)==PlanningProvenance.Match.RELEVANT_EQUIVALENT);
        PlanningProvenance.remember(root,state,changed);check(Files.readString(file).equals(original));
        for(String key:List.of("titan_relics:colossus","c:is_forest","c:is_river","other:structure")) {
            var invalid=changed.deepCopy();invalid.getAsJsonObject("biomeTags").remove(key);
            check(PlanningProvenance.compare(root,state,invalid)==PlanningProvenance.Match.DIFFERENT);
            check(PlanningSignature.differingSections(relevant,PlanningSignature.relevantProjection(invalid)).equals(List.of("biomeTags")));
        }
        for(String key:List.of("generator","structure/colossus","templates")) {
            var invalid=changed.deepCopy();invalid.getAsJsonObject(key).addProperty("test",true);
            check(PlanningProvenance.compare(root,state,invalid)==PlanningProvenance.Match.DIFFERENT);
            check(PlanningSignature.differingSections(relevant,PlanningSignature.relevantProjection(invalid)).equals(List.of(key)));
        }
        var invalid=baseline.deepCopy();invalid.getAsJsonArray("biomes").get(0).getAsJsonObject().addProperty("id","other:biome");
        check(PlanningProvenance.compare(root,state,invalid)==PlanningProvenance.Match.DIFFERENT);
        for(String component:List.of("generator","set/a","structure/a","processors/a","pool/a","interior/a")) {
            var referenced=baseline.deepCopy();var data=new JsonObject();data.addProperty("tag","#other:unknown");referenced.add(component,data);
            check(PlanningSignature.relevantProjection(referenced).getAsJsonObject("biomeTags").has("other:unknown"));
        }
        Files.writeString(file,"{");
        check(PlanningProvenance.compare(root,state,baseline)==PlanningProvenance.Match.EXACT);
        check(PlanningProvenance.compare(root,state,changed)==PlanningProvenance.Match.DIFFERENT);
        PlanningProvenance.remember(root,state,baseline);check(Files.readString(file).equals("{"));

        Path legacy=root.resolve("legacy");
        state.fingerprintFormat=0;state.fingerprint=DistributionJournal.hash(baseline.toString());
        PlanningProvenance.remember(legacy,state,baseline);
        String previous=System.getProperty(PlanningFingerprint.RECOVERY_PROPERTY);
        try {
            check(PlanningProvenance.compare(legacy,state,baseline)==PlanningProvenance.Match.EXACT);
            check(PlanningProvenance.compare(legacy,state,changed)==PlanningProvenance.Match.DIFFERENT);
            System.setProperty(PlanningFingerprint.RECOVERY_PROPERTY,state.fingerprint+":"+hash(changed));
            check(PlanningProvenance.compare(legacy,state,changed)==PlanningProvenance.Match.DIFFERENT);
            Files.writeString(legacy.resolve(PlanningProvenance.FILE),"{}");
            check(PlanningProvenance.compare(legacy,state,baseline)==PlanningProvenance.Match.EXACT);
            check(PlanningProvenance.compare(legacy,state,changed)==PlanningProvenance.Match.EXACT);
        }finally {
            if(previous==null)System.clearProperty(PlanningFingerprint.RECOVERY_PROPERTY);
            else System.setProperty(PlanningFingerprint.RECOVERY_PROPERTY,previous);
        }

        Path current=root.resolve("current");
        state.fingerprintFormat=PlanningFingerprint.FORMAT;state.fingerprint=hash(relevant);
        check(state.fingerprintFormat==2 && PlanningProvenance.compare(current,state,relevant)==PlanningProvenance.Match.EXACT);
        PlanningProvenance.remember(current,state,relevant);
        check(PlanningProvenance.compare(current,state,PlanningSignature.relevantProjection(changed))==PlanningProvenance.Match.EXACT);
        check(PlanningProvenance.compare(current,state,PlanningSignature.relevantProjection(invalid))==PlanningProvenance.Match.DIFFERENT);
        Path previousFormatTwo=root.resolve("previous-format-two");
        var oldRelevant=PlanningSignature.relevantProjection(absent);
        oldRelevant.getAsJsonObject("biomeTags").add("forge:is_desert",new JsonArray());
        var previousFormatTwoState=new DistributionJournal.State();
        previousFormatTwoState.fingerprintFormat=2;previousFormatTwoState.fingerprint=hash(oldRelevant);
        PlanningProvenance.remember(previousFormatTwo,previousFormatTwoState,oldRelevant);
        check(PlanningProvenance.compare(previousFormatTwo,previousFormatTwoState,PlanningSignature.relevantProjection(absent))
                ==PlanningProvenance.Match.RELEVANT_EQUIVALENT);
        check(PlanningProvenance.compare(previousFormatTwo,previousFormatTwoState,relevant)==PlanningProvenance.Match.DIFFERENT);
        Files.writeString(current.resolve(PlanningProvenance.FILE),"not json");
        check(PlanningProvenance.compare(current,state,relevant)==PlanningProvenance.Match.EXACT);
        Path blocked=root.resolve("blocked");Files.writeString(blocked,"unwritable evidence parent");
        PlanningProvenance.remember(blocked,state,relevant);check(Files.readString(blocked).equals("unwritable evidence parent"));
        System.out.println("PASS: "+assertions+" planning signature/provenance assertions");
    }
}
