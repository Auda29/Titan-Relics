"""Check player artifacts against all frozen Alpha 5 template and target contracts."""
from __future__ import annotations
import argparse,gzip,hashlib,json,tomllib
from pathlib import Path
import zipfile
from release_version import release_version

ROOT=Path(__file__).resolve().parents[1]
VERSION=release_version()


def verify(path: Path,loader: str,minecraft: str) -> dict:
    with zipfile.ZipFile(path) as archive:
        names=archive.namelist()
        if len(names)!=len(set(names)):raise ValueError('Duplicate archive entries')
        java=21 if minecraft.startswith('1.') else 25
        primary_fabric=loader=='fabric' and minecraft=='26.2'
        if loader=='fabric':
            metadata=json.loads(archive.read('fabric.mod.json'))
            game_target='~26.2' if primary_fabric else minecraft
            if metadata['id']!='titan_relics' or metadata['version']!=VERSION or metadata['depends']['minecraft']!=game_target:
                raise ValueError('Wrong version/loader/game target')
            if metadata['depends']['java']!='>='+str(java):raise ValueError('Wrong minimum Java version')
            if minecraft=='1.21.1':
                if metadata['depends'].get('lithostitched')!='>=1.8.0 <1.9.0':raise ValueError('Wrong Lithostitched target range')
            elif minecraft in ('1.21.11','26.3'):
                from prepare_additional_ports import TARGETS as additional
                if metadata['depends'].get('lithostitched')!=additional[minecraft]['lithostitched']:raise ValueError('Wrong Lithostitched target pin')
        elif loader=='neoforge':
            if 'fabric.mod.json' in names:raise ValueError('Fabric metadata in native archive')
            metadata=tomllib.loads(archive.read('META-INF/neoforge.mods.toml').decode())
            from prepare_alpha5_neoforge import TARGETS
            target=TARGETS[minecraft]
            if len(metadata['mods'])!=1 or metadata['mods'][0]['modId']!='titan_relics' or metadata['mods'][0]['version']!=VERSION:raise ValueError('Wrong native mod metadata')
            dependencies={d['modId']:d for d in metadata['dependencies']['titan_relics']}
            if set(dependencies)!={'minecraft','neoforge','lithostitched'}:raise ValueError('Wrong native dependencies')
            litho_range=target.get('litho_range',f"[{target.get('litho_version','1.8.0')}]")
            for mod,version in (('minecraft',f'[{minecraft}]'),('neoforge',f"[{target['neo']},)"),('lithostitched',litho_range)):
                if dependencies[mod]['versionRange']!=version or dependencies[mod]['type']!='required':raise ValueError('Wrong native target pin')
        else:raise ValueError('Unknown loader')
        templates=set();manifests=[]
        for name in names:
            if not(name.startswith('titan_relics.') and name.endswith('integration.json')):continue
            manifest=json.loads(archive.read(name));manifests.append(name)
            manifest_target=manifest.get('compatibility_target')
            # The primary Fabric build packages the frozen source manifests
            # directly. Generated ports add the compatibility marker.
            if manifest_target!=minecraft and not(primary_fabric and manifest_target is None):
                raise ValueError('Missing compatibility contract: '+name)
            if loader=='neoforge' and manifest.get('loader')!='neoforge':raise ValueError('Wrong manifest loader')
            for entry in manifest['structures']:
                for field in ('single_template','worldgen_template'):
                    template='data/titan_relics/structure/'+entry[field]['path'];templates.add(template)
                    if hashlib.sha256(archive.read(template)).hexdigest()!=entry[field]['sha256']:raise ValueError('Template binding mismatch: '+template)
        if len(manifests)!=7 or len(templates)!=42:raise ValueError('Missing frozen interior revision/template')
        if {n for n in names if n.endswith('.nbt')}!=templates:raise ValueError('Extra or missing templates')
        classes=[n for n in names if n.endswith('.class')]
        if not classes:raise ValueError('No runtime code')
        for name in classes:
            data=archive.read(name)
            if not name.startswith('de/relics/') or any(s in name for s in ('Checks','Tests','testmixin','validation/')):
                raise ValueError('Unexpected/test-only class in player artifact: '+name)
            if data[:4]!=bytes.fromhex('cafebabe') or int.from_bytes(data[6:8],'big')!=java+44:raise ValueError('Wrong Java class target: '+name)
            if loader=='neoforge' and b'net/fabricmc/' in data:raise ValueError('Fabric API in native class: '+name)
        if any(n.endswith('.jar') for n in names):raise ValueError('Bundled dependency JAR')
        mixins=json.loads(archive.read('titan_relics.mixins.json'))
        if not mixins['required'] or mixins['compatibilityLevel']!='JAVA_'+str(java):raise ValueError('Wrong mixin target')
        for name in mixins['mixins']:
            if mixins['package'].replace('.','/')+'/'+name+'.class' not in classes:raise ValueError('Missing required mixin: '+name)
        client=json.loads(archive.read('titan_relics.client.mixins.json'))
        if not client['required'] or client['compatibilityLevel']!='JAVA_'+str(java) or client.get('mixins'):
            raise ValueError('Client mixins must remain client-only with the matching Java target')
        if client['package']!='de.relics.client.mixin' or client['client']!=['CreateWorldSettingsMixin','WorldGenerationTabMixin']:
            raise ValueError('Wrong client mixin namespace or screen integration')
        for name in client['client']:
            if client['package'].replace('.','/')+'/'+name+'.class' not in classes:raise ValueError('Missing required client mixin: '+name)
        if 'DistributionSpawnMixin' not in mixins['mixins']:raise ValueError('Missing live-server distribution hook')
        if 'de/relics/client/DistributionSettingsScreen.class' not in classes or 'de/relics/client/mixin/WorldGenerationTabMixin.class' not in classes:
            raise ValueError('Missing distribution settings menu')
        if ('de/relics/distribution/TerrainContacts.class' not in classes
                or b'relics-distribution-v6-modded-terrain' not in archive.read('de/relics/distribution/DistributionSettings.class')):
            raise ValueError('Missing revision-4 distribution policy or terrain contacts')
        if loader=='fabric' and {'config':'titan_relics.client.mixins.json','environment':'client'} not in metadata['mixins']:
            raise ValueError('Fabric menu mixins are not client-scoped')
        if loader=='neoforge' and {'config':'titan_relics.client.mixins.json'} not in metadata['mixins']:
            raise ValueError('NeoForge menu mixins are not registered')
        substitutions=json.loads(archive.read('titan_relics.gameplay.tower_summit.integration.json')).get('block_substitutions',{})
    return {'file':path.name,'sha256':hashlib.sha256(path.read_bytes()).hexdigest(),'loader':loader,'minecraft':minecraft,
            'version':VERSION,'java_class_major':java+44,'templates':len(templates),'frozen_manifests':len(manifests),'runtime_classes':len(classes),'block_substitutions':substitutions,'passed':True}


if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__);p.add_argument('artifact',type=Path);p.add_argument('--loader',default='fabric');p.add_argument('--minecraft',default='1.21.1')
    a=p.parse_args();print(json.dumps(verify(a.artifact,a.loader,a.minecraft),indent=2))
