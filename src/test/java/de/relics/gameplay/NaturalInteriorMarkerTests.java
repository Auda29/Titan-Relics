package de.relics.gameplay;

import net.minecraft.core.BlockPos;

public final class NaturalInteriorMarkerTests {
    private static void check(boolean valid,String message) {
        if(!valid)throw new AssertionError(message);
    }

    public static void verify() {
        var data=new NaturalInteriors.ChunkData();
        var cert=new NaturalInteriors.Certificate(NaturalInteriors.REVISION,"colossus","natural:test",0,64,0,1);
        data.sites.put("null-certificate",null);
        data.sites.put("unknown-revision",new NaturalInteriors.Certificate("unknown","colossus","natural:unknown",0,64,0,0));
        data.sites.put("null-site",new NaturalInteriors.Certificate(cert.revision(),cert.asset(),null,0,64,0,0));
        data.sites.put("null-asset",new NaturalInteriors.Certificate(cert.revision(),null,"natural:missing_asset",0,64,0,0));
        data.sites.put("invalid-rotation",new NaturalInteriors.Certificate(cert.revision(),cert.asset(),"natural:bad_rotation",0,64,0,4));
        data.sites.put(cert.site(),cert);

        var asset=NaturalInteriors.manifest().getAsJsonArray("structures").asList().stream()
                .map(entry->entry.getAsJsonObject()).filter(entry->entry.get("id").getAsString().equals(cert.asset()))
                .findFirst().orElseThrow();
        for(String role:new String[]{"colossus_vault","colossus_trial_spawner"}) {
            var marker=asset.getAsJsonObject("gameplay").getAsJsonArray("markers").asList().stream()
                    .map(entry->entry.getAsJsonObject()).filter(entry->entry.get("role").getAsString().equals(role))
                    .findFirst().orElseThrow();
            BlockPos pos=NaturalInteriors.marker(cert,marker);
            check(NaturalInteriors.hasMarker(data,pos,null),"Malformed certificates must leave valid pending markers protected");
            check(NaturalInteriors.hasMarker(data,pos,role),"Managed marker remains identifiable without a ledger");
            check(!NaturalInteriors.hasMarker(data,pos.below(100),role),"Unrelated block remains unmanaged");
            data.completed.add(cert.site()+"/"+marker.get("id").getAsString());
            check(!NaturalInteriors.hasMarker(data,pos,null),"Completed marker is no longer pending");
            check(NaturalInteriors.hasMarker(data,pos,role),"Completed managed marker is still identifiable");
            var completed=data.completed;
            data.completed=null;
            check(NaturalInteriors.hasMarker(data,pos,null),"Missing completed set must leave valid markers protected");
            check(!NaturalInteriors.hasMarker(data,pos.below(100),null),"Missing completed set must leave unrelated blocks usable");
            check(NaturalInteriors.hasMarker(data,pos,role),"Managed lookup does not require completed actions");
            data.completed=completed;
        }

        data.sites=null;
        check(!NaturalInteriors.hasMarker(data,BlockPos.ZERO,"colossus_vault"),"Missing sites must be safe");
        check(!NaturalInteriors.hasMarker(null,BlockPos.ZERO,null),"Missing attachment must be safe");
        System.out.println("PASS: 18 natural interior marker assertions");
    }
}
