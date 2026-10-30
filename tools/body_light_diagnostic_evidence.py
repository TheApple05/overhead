"""Strict constructed BODY UV2 evidence. Never natural, compatibility, timing or GPU acceptance."""
from __future__ import annotations
import hashlib
import math
from pathlib import Path

from early_ocean_pixels import png_dimensions
from shader_compatibility_evidence import CLOCK_POLICY, number, sha256_value
from shader_material_diagnostic_evidence import (ROLE_ABI_POLICY, ROLES, SELECTION_KEYS, PREP_POLICY, POPULATION_POLICY,
    TOPOLOGY_MAX_QUADS, CLOUD_OPTION_POLICY, FRAME_BINDING, INITIAL_HOLD_READINESS_POLICY,
    keys, integer, role_counts, ownership, player_anchor, extraction_evidence, position)

POLICY='fixed-animals-two-wet-distances-body-block-light-floors-v1'
MIDPOINT_POLICY='fixed-animals-two-wet-distances-body-block-light-midpoint-v2'
FRAMING_POLICY='same-original-animals-anchored-native-eye-eight-then-twelve-metres-v1'
PRODUCTION_SHA256='a02fd8fb55be32382ac99dbc30b3150e2fa66bd8a6d489466350d1ee5a658c66'
DISTANCES=(8,12)
BLOCK_FLOORS=(0,128,240)
VARIANTS=('REFERENCE','FLOOR8','FLOOR15')
MIDPOINT_FLOORS=(0,192,240)
MIDPOINT_VARIANTS=('REFERENCE','FLOOR12','FLOOR15')
MIDPOINT_PLAN={'policy':MIDPOINT_POLICY,'minimumBlockFloors':list(MIDPOINT_FLOORS),'variants':list(MIDPOINT_VARIANTS)}
ATTRIBUTES=('positionSha256','colorSha256','uvSha256','overlaySha256','normalSha256','lightSha256')
ROOT_KEYS={'schemaVersion','policy','status','productionJarSha256','qaSourceSha256','qaClassSha256','requestedShaderPack',
    'clockPolicy','sourceScope','populationPolicy','bodyInputPolicy','bodyBaselinePolicy','compositingLimitation','waterSurfaceIntegrationTested',
    'naturalVisibilityAcceptance','compatibilityAcceptance','performanceAcceptance','gpuCompletionClaimed','worldClosedNormally',
    'frames','stations','pipelineAssignments','sourceSelection','worldSourceIdentity','initialFraming','playerAnchor','cloudOptionSetup','lastRendererDiagnostics'}
FRAME_KEYS={'name','distance','bodyLightVariant','bodyBlockFloor','bodySkyPolicy','bodyRoute','coreRoute','haloVisible','screenshot','sourceValidation','sourcePoseSha256','sourceRoleSha256',
    'relativePackedSha256','packedRoleSha256','cameraSha256','projectionSha256','sourceVertexCounts','extractionDiagnostics','submission',
    'irisState','shaderClock','ownership','controlsSha256','actualCamera','playerAnchor','animalMetrics','worldIdentity'}

def require(value,message):
    if not value: raise ValueError('Body-light diagnostic rejected: '+message)

def xyz(value):
    position(value)
    return tuple(value[k] for k in ('x','y','z'))

def camera(value):
    keys(value,{'player','eye','camera','cameraSha256','projectionSha256','renderFrame'},'actual camera')
    for key in ('player','eye','camera'): xyz(value[key])
    require(all(sha256_value(value[k]) for k in ('cameraSha256','projectionSha256')) and integer(value['renderFrame'],1,10**12),'actual camera identity missing')
    return value

def readiness(value,actual=None):
    keys(value,{'policy','tickLimit','polls','stableDistinctTicks','observations','maxCameraEyeDelta'},'native eye readiness')
    require(value['policy']==INITIAL_HOLD_READINESS_POLICY and type(value['tickLimit']) is int and value['tickLimit']==80
        and integer(value['polls'],1,160) and type(value['stableDistinctTicks']) is int and value['stableDistinctTicks']==2
        and number(value['maxCameraEyeDelta']) and isinstance(value['observations'],list) and len(value['observations'])==2,'bounded two-tick readiness missing')
    for row in value['observations']:
        keys(row,{'clientTick','renderFrame','camera','eye'},'native eye observation')
        require(integer(row['clientTick'],1,10**12) and integer(row['renderFrame'],1,10**12)
            and math.dist(xyz(row['camera']),xyz(row['eye']))<=1e-4,'native camera is not actual anchored eye')
    first,last=value['observations']
    require(first['clientTick']<last['clientTick']<=first['clientTick']+80 and first['renderFrame']<last['renderFrame'],'readiness reused tick/frame')
    if actual is not None:
        require(last['renderFrame']<=actual['renderFrame'] and last['camera']==actual['camera'] and last['eye']==actual['eye'],
            'readiness observations do not belong to the settled actual camera')

def selection(value):
    keys(value,SELECTION_KEYS,'original source selection')
    numeric=SELECTION_KEYS-{'sourceBudgetAppliedBeforeSelection','topologyCases','prepPolicy','populationPolicy'}
    require(all(integer(value[k]) for k in numeric) and 80<=value['prepTickCount']<=240 and value['prepPolicy']==PREP_POLICY
        and value['sourcePrefixCap']==8192 and value['sourceBudgetAppliedBeforeSelection'] is True
        and value['retainedAnimalCap']==24 and value['populationPolicy']==POPULATION_POLICY
        and 0<value['selectedAnimals']<=value['originalVisibleAnimals']<=24
        and 0<value['originalQuadBudget'] and value['originalReadBudget']==256
        and value['originalSwarmQuadCount']<=value['originalQuadBudget'] and value['originalBlockReads']<=256
        and value['excludedEffectQuads']<=value['originalSwarmQuadCount']
        and value['excludedBySourceCapAnimalGroups']+value['selectedAnimals']<=value['originalVisibleAnimals'],'original budgets changed')
    keys(value['topologyCases'],TOPOLOGY_MAX_QUADS,'four original producer topologies')
    totals=dict.fromkeys(ROLES,0);animals=0
    for name,max_quads in TOPOLOGY_MAX_QUADS.items():
        case=value['topologyCases'][name];keys(case,{'animals','roleVertexCounts'},'topology case');role_counts(case['roleVertexCounts'],source=True)
        require(integer(case['animals'],1,24) and sum(case['roleVertexCounts'].values())==case['animals']*max_quads*6
            and all(x%6==0 for x in case['roleVertexCounts'].values()),'incomplete topology or inferred roles')
        animals+=case['animals']
        for role in ROLES: totals[role]+=case['roleVertexCounts'][role]
    require(animals==value['selectedAnimals'],'original complete animal count differs')
    return totals

def attributes(value,count,*,body,input):
    keys(value,{'vertices','attributeSha256','sourceLightDistribution','forwardedLightDistribution','blockLightDeltaDistribution','sourceAlphaDistribution','onlyBodyUv2Changed'},'actual selected stream audit')
    require(integer(value['vertices'],1) and value['vertices']==count and value['onlyBodyUv2Changed'] is True,'actual sink count differs')
    keys(value['attributeSha256'],ATTRIBUTES,'component attribute hashes')
    require(all(sha256_value(x) for x in value['attributeSha256'].values()),'actual position/color/uv/normal/light hash missing')
    for key in ('sourceLightDistribution','forwardedLightDistribution'):
        lights=value[key];require(isinstance(lights,dict) and 0<len(lights)<=256 and sum(lights.values())==count
            and all(isinstance(k,str) and len(k)<=7 and integer(v,1) for k,v in lights.items()),'bounded exact light distribution missing')
        for pair in lights:
            require(pair.count(',')==1 and all(p.isdigit() and 0<=int(p)<=240 and int(p)%16==0 for p in pair.split(',')),'invalid raw UV2 pair')
    if body:
        require(set(value['sourceLightDistribution'])=={'0,240','240,240'},'original mixed BODY light distribution missing')
        expected={};deltas={}
        for pair,vertices in value['sourceLightDistribution'].items():
            block,sky=(int(part) for part in pair.split(','));out=max(block,input)
            target=f'{out},{sky}';expected[target]=expected.get(target,0)+vertices
            change=str(out-block);deltas[change]=deltas.get(change,0)+vertices
        require(value['forwardedLightDistribution']==expected and value['blockLightDeltaDistribution']==deltas,
            'BODY minimum floor lowered brighter inputs, changed sky, or lost exact deltas')
    else: require(value['sourceLightDistribution']==value['forwardedLightDistribution'],'CORE light input changed')
    if not body:require(value['blockLightDeltaDistribution']=={'0':count},'CORE block light changed')
    alpha=value['sourceAlphaDistribution'];require(isinstance(alpha,dict) and 0<len(alpha)<=256 and sum(alpha.values())==count
        and all(k.isdigit() and 0<=int(k)<=255 and integer(v,1) for k,v in alpha.items()),'source alpha distribution missing')

def validate_body_light_report(report,*,production_sha256,qa_source_sha256,qa_class_sha256,requested_shader_pack,evidence_root,midpoint=False):
    require(type(midpoint) is bool,'explicit variant selector must be boolean')
    keys(report,ROOT_KEYS|({'variantPlan'} if midpoint else set()),'report')
    if midpoint: require(report['variantPlan']==MIDPOINT_PLAN,'explicit midpoint policy/plan differs')
    require(production_sha256==PRODUCTION_SHA256 and all(sha256_value(x) for x in (qa_source_sha256,qa_class_sha256))
        and type(report['schemaVersion']) is int and report['schemaVersion']==1 and report['policy']==(MIDPOINT_POLICY if midpoint else POLICY)
        and report['status']=='captures_completed_requires_visual_review' and report['productionJarSha256']==production_sha256
        and report['qaSourceSha256']==qa_source_sha256 and report['qaClassSha256']==qa_class_sha256
        and report['requestedShaderPack']==requested_shader_pack=='photon_v1.4.zip' and report['clockPolicy']==CLOCK_POLICY
        and report['sourceScope']=='same-complete-original-admitted-animal-world-snapshot-six-images'
        and report['populationPolicy']==POPULATION_POLICY
        and report['bodyInputPolicy']=='only-LIT_BODY-block-light-minimum-floor-original-sky-and-other-attributes-preserved'
        and report['bodyBaselinePolicy']==('REFERENCE-is-exact-original-selected-stream-FLOOR12-and-FLOOR15-preserve-already-brighter-inputs'
            if midpoint else 'REFERENCE-is-exact-original-selected-stream-FLOOR8-and-FLOOR15-preserve-already-brighter-inputs')
        and report['compositingLimitation']=='body-and-core-partitioned-between-render-types-same-order-in-all-six-images'
        and report['worldClosedNormally'] is True and all(report[k] is False for k in ('waterSurfaceIntegrationTested','naturalVisibilityAcceptance',
            'compatibilityAcceptance','performanceAcceptance','gpuCompletionClaimed')),'identity, scope or normal lifecycle differs')
    cloud=report['cloudOptionSetup'];keys(cloud,{'policy','before','configured','restored','configuredBeforeEvidence','restoredFinally'},'cloud lifetime')
    require(cloud['policy']==CLOUD_OPTION_POLICY and cloud['before'] in ('OFF','FAST','FANCY') and cloud['configured']=='FANCY'
        and cloud['restored']==cloud['before'] and cloud['configuredBeforeEvidence'] is True and cloud['restoredFinally'] is True,'FANCY setup/finally restore missing')
    counts=selection(report['sourceSelection']);world=report['worldSourceIdentity'];keys(world,{'sourcePoseSha256','sourceRoleSha256'},'original world identity')
    require(all(sha256_value(x) for x in world.values()),'world pose/role hash missing')
    assignments=report['pipelineAssignments'];require(isinstance(assignments,list) and len(assignments)==4,'four actual early assignments required')
    bindings={}
    for row in assignments:
        keys(row,{'pipeline','actualProgramValue','completedAssignment','reverseDepth'},'completed actual assignment')
        require(row['completedAssignment'] is True and type(row['reverseDepth']) is bool
            and row['actualProgramValue'] in ('ENTITIES_TRANSLUCENT','EMISSIVE_ENTITIES') and isinstance(row['pipeline'],str)
            and row['pipeline'].startswith('overhead_qa:pipeline/body_light_') and row['pipeline'] not in bindings,'actual assignment invalid/duplicated')
        bindings[row['pipeline']]=row
    require({(r['actualProgramValue'],r['reverseDepth']) for r in assignments}=={(p,r) for p in ('ENTITIES_TRANSLUCENT','EMISSIVE_ENTITIES') for r in (False,True)},'missing forward/reverse observed program')
    initial=report['initialFraming'];keys(initial,{'rawPreHold','readiness','settled'},'original held framing');readiness(initial['readiness'],initial['settled'])
    raw=camera(initial['rawPreHold']);settled=camera(initial['settled'])
    require(raw['player']==settled['player'] and abs(raw['eye']['y']-settled['eye']['y'])<=1e-6
        and math.dist(xyz(settled['camera']),xyz(settled['eye']))<=1e-4,'original height or camera-eye agreement changed')
    stations=report['stations'];require(isinstance(stations,list) and len(stations)==2,'two predeclared actual camera stations required')
    last_closed=None
    for index,distance in enumerate(DISTANCES):
        station=stations[index];keys(station,{'policy','distance','schoolCenter','plannedFoot','previousClosedAnchor','readiness','actual',
            'cameraLoadedSourceWater','insideKnownPool','nativeCameraUnmodified'},'station')
        require(station['policy']==FRAMING_POLICY and type(station['distance']) is int and station['distance']==distance
            and all(station[k] is True for k in ('cameraLoadedSourceWater','insideKnownPool','nativeCameraUnmodified')),'framing policy/distance/water differs')
        readiness(station['readiness'],station['actual']);actual=camera(station['actual']);closed=player_anchor(station['previousClosedAnchor'],active=False)
        require(closed['target']==(settled['player'] if index==0 else stations[0]['actual']['player']),'old hold did not close at the expected actual player pose')
        center=xyz(station['schoolCenter']);eye=xyz(settled['eye']);foot=xyz(settled['player']);dx,dz=eye[0]-center[0],eye[2]-center[2];length=math.hypot(dx,dz)
        require(length>1e-6,'original view direction missing');target=(center[0]+dx/length*distance,foot[1],center[2]+dz/length*distance)
        require(math.dist(xyz(station['plannedFoot']),target)<=1e-6,'station changed original viewing direction')
        for kind in ('player','eye','camera'):
            p=xyz(actual[kind]);require(180<=p[0]<212 and -16<=p[2]<16 and 75<=p[1]<80
                and abs(p[0]-target[0])<=1e-4 and abs(p[2]-target[2])<=1e-4
                and abs(p[1]-(foot[1] if kind=='player' else eye[1]))<=(1e-4 if kind=='camera' else 1e-6),'actual camera/foot/eye did not retain planned wet pose/height')
        if index: require(station['schoolCenter']==stations[0]['schoolCenter'],'source center changed between camera stations')
        last_closed=closed
    final_anchor=player_anchor(report['playerAnchor'],active=False)
    require(final_anchor['target']==stations[-1]['actual']['player'],'final anchor cleanup lost actual far pose')
    root=Path(evidence_root).absolute();require(root==root.resolve() and root.is_dir(),'isolated real evidence directory required')
    frames=report['frames'];require(isinstance(frames,list) and len(frames)==6,'exact six predeclared frames required')
    previous=None;clock=None;seen=set();images=[];source_validation=None;camera_anchor=None
    for index,frame in enumerate(frames):
        keys(frame,FRAME_KEYS,'frame');distance=DISTANCES[index//3];light=(MIDPOINT_FLOORS if midpoint else BLOCK_FLOORS)[index%3]
        variant=(MIDPOINT_VARIANTS if midpoint else VARIANTS)[index%3];station=stations[index//3]
        require(frame['name']==f'body-light-{distance}m-{variant.lower()}' and type(frame['distance']) is int and frame['distance']==distance
            and frame['bodyLightVariant']==variant and type(frame['bodyBlockFloor']) is int and frame['bodyBlockFloor']==light
            and frame['bodySkyPolicy']=='preserve-original' and frame['bodyRoute']=='ENTITIES_TRANSLUCENT'
            and frame['coreRoute']=='EMISSIVE_ENTITIES' and frame['haloVisible'] is False,'predeclared BODY light/camera/route order changed')
        require(all(frame[k]==v for k,v in world.items()) and frame['sourceVertexCounts']==counts,'original world snapshot/role/count changed')
        require(frame['worldIdentity']=={'qaWorldOrdinal':1,'snapshotMatchesCapturedWorld':True,'activeWorldMatchesCaptured':True}
            and type(frame['worldIdentity']['qaWorldOrdinal']) is int,'captured snapshot/current world identity differs')
        role_counts(frame['sourceVertexCounts'],source=True);extraction_evidence(frame['extractionDiagnostics'],report['sourceSelection'])
        require(frame['extractionDiagnostics']['actualVertices']==sum(counts.values()),'source lost complete triangles')
        for key in ('relativePackedSha256','packedRoleSha256','cameraSha256','projectionSha256','controlsSha256'):require(sha256_value(frame[key]),'relative/world identity missing')
        actual=camera(frame['actualCamera']);require(all(frame[k]==actual[k]==station['actual'][k] for k in ('cameraSha256','projectionSha256')),'relative Packed camera does not match actual anchored view')
        require(all(actual[k]==station['actual'][k] for k in ('player','eye','camera')),'actual camera pose drifted during capture')
        anchor=player_anchor(frame['playerAnchor'],active=True);require(anchor['target']==actual['player'],'captured anchor differs from actual player')
        if index%3:
            require(camera_anchor is not None and anchor['endClientTicks']>camera_anchor['endClientTicks'],'same-camera anchor ticks did not advance')
        camera_anchor=anchor
        validation=frame['sourceValidation'];keys(validation,{'sourceWater','checkedVertices','checkedCells'},'fresh source water validation')
        require(validation['sourceWater'] is True and integer(validation['checkedVertices'],1) and integer(validation['checkedCells'],1)
            and validation['checkedVertices']*3==sum(counts.values())*2 and validation['checkedCells']>=sum(counts.values())//6,'water validation incomplete')
        if source_validation is None: source_validation=validation
        else: require(validation==source_validation,'original source water validation changed')
        ownership(frame['ownership']);require(frame['ownership']['saved']['settingsMatchProductionDefaults'] is True,'saved production settings changed')
        require(frame['irisState']=={'irisPresent':True,'shaderPackInUse':True,'packName':requested_shader_pack,'fallback':False,'storedErrorPresent':False},'wrong/fallback/error shader')
        current=frame['shaderClock'];keys(current,{'policy','lastFrameTime','frameTimeCounter'},'live shader clock')
        require(current['policy']==CLOCK_POLICY and number(current['lastFrameTime']) and number(current['frameTimeCounter'])
            and (clock is None or current['frameTimeCounter']>clock),'shader clock froze/reset');clock=current['frameTimeCounter']
        sub=frame['submission'];keys(sub,{'frameSerial','completedMainCalls','actualProgramVertices','actualEmitterReturns','bodyAttributes','coreAttributes',
            'actualProgramObservation','actualPipelines','shadowCalls','staleCalls','nativeCalls','lodCalls','gpuCompletionClaimed','imageFrameBinding'},'actual returned program counts')
        require(integer(sub['frameSerial'],1,10**12) and type(sub['completedMainCalls']) is int and sub['completedMainCalls']==2
            and sub['actualProgramVertices']=={'ENTITIES_TRANSLUCENT':counts['LIT_BODY'],'EMISSIVE_ENTITIES':counts['ORGANISM_CORE']}
            and sub['actualEmitterReturns']=={**counts,'SOFT_HALO':0} and sub['actualProgramObservation']=='completed-assignPipeline-actual-enum-and-owned-render-type-callback-v1'
            and sub['imageFrameBinding']==FRAME_BINDING and sub['gpuCompletionClaimed'] is False
            and all(type(sub[k]) is int and sub[k]==0 for k in ('shadowCalls','staleCalls','nativeCalls','lodCalls')),'actual complete callbacks/program counts missing')
        keys(sub['actualPipelines'],{'body','core'},'actual submitted pipelines')
        for kind,program in (('body','ENTITIES_TRANSLUCENT'),('core','EMISSIVE_ENTITIES')):
            pipeline=sub['actualPipelines'][kind];require(pipeline in bindings and bindings[pipeline]['actualProgramValue']==program,'submitted pipeline lacks completed actual program witness')
        attributes(sub['bodyAttributes'],counts['LIT_BODY'],body=True,input=light);attributes(sub['coreAttributes'],counts['ORGANISM_CORE'],body=False,input=light)
        metrics=frame['animalMetrics'];require(isinstance(metrics,list) and len(metrics)==report['sourceSelection']['selectedAnimals'],'all retained animals need projected sizes')
        body_corners=0;total_quads=0
        for ordinal,row in enumerate(metrics):
            keys(row,{'rangeOrdinal','firstQuad','quadCount','bodySourceCorners','bodyProjectedWidthPixels','bodyProjectedHeightPixels','bodyNdcBounds',
                'minBodyDistance','maxBodyDistance','bodyMinSourceAlpha','bodyMaxSourceAlpha','bodySourceAlphaDistribution'},'per-animal projected body metrics')
            require(type(row['rangeOrdinal']) is int and row['rangeOrdinal']==ordinal and row['firstQuad']==total_quads and integer(row['quadCount'],1,48)
                and integer(row['bodySourceCorners'],4) and row['bodySourceCorners']%4==0,'animal range order/whole topology changed')
            bounds=row['bodyNdcBounds'];require(isinstance(bounds,list) and len(bounds)==4 and all(number(x,-1,1) for x in bounds)
                and bounds[2]>=bounds[0] and bounds[3]>=bounds[1] and abs(row['bodyProjectedWidthPixels']-(bounds[2]-bounds[0])*960)<=1e-6
                and abs(row['bodyProjectedHeightPixels']-(bounds[3]-bounds[1])*540)<=1e-6
                and number(row['minBodyDistance']) and number(row['maxBodyDistance']) and row['maxBodyDistance']>=row['minBodyDistance'],'projected body size/distance missing or clipped')
            require(integer(row['bodyMinSourceAlpha'],0,255) and integer(row['bodyMaxSourceAlpha'],0,255)
                and row['bodyMinSourceAlpha']<=row['bodyMaxSourceAlpha'],'body source alpha invalid')
            dist=row['bodySourceAlphaDistribution'];require(isinstance(dist,dict) and dist and sum(dist.values())==row['bodySourceCorners']
                and all(k.isdigit() and 0<=int(k)<=255 and integer(v,1) for k,v in dist.items()),'per-animal source alpha histogram missing')
            total_quads+=row['quadCount'];body_corners+=row['bodySourceCorners']
        require(total_quads*6==sum(counts.values()) and body_corners*3==counts['LIT_BODY']*2,'per-animal metrics omit source/body geometry')
        if previous is not None:
            require(frame['controlsSha256']==previous['controlsSha256'] and frame['ownership']==previous['ownership'],'saved/effective controls changed')
            if index%3:
                require(sub['frameSerial']>previous['submission']['frameSerial'],'completed same-station frame serial did not advance')
                for key in ('relativePackedSha256','packedRoleSha256','cameraSha256','projectionSha256','animalMetrics','sourceVertexCounts'):require(frame[key]==previous[key],'same-camera original geometry drifted')
                for kind in ('bodyAttributes','coreAttributes'):
                    now=sub[kind];old=previous['submission'][kind]
                    for key in ('vertices','sourceLightDistribution','sourceAlphaDistribution'):require(now[key]==old[key],'original emitted distributions changed')
                    for key in ATTRIBUTES:
                        if kind!='bodyAttributes' or key!='lightSha256':require(now['attributeSha256'][key]==old['attributeSha256'][key],'non-diagnostic attribute changed')
        path=Path(frame['screenshot']).absolute();require(path==path.resolve() and path.parent==root and path.name==frame['name']+'.png'
            and path.is_file() and path not in seen and png_dimensions(path)==(1920,1080),'original PNG missing/aliased/outside/wrong size')
        seen.add(path);images.append({'file':path.name,'sha256':hashlib.sha256(path.read_bytes()).hexdigest()});previous=frame
    for station_index,closed in ((0,stations[1]['previousClosedAnchor']),(1,final_anchor)):
        captured=frames[station_index*3+2]['playerAnchor']
        require(all(closed[key]==captured[key] for key in ('target','yaw','pitch'))
            and all(closed[key]>=captured[key] for key in ('endClientTicks','immediateApplications','poseCorrections','maxPositionCorrection','maxVelocity')),
            'station hold closed before its final capture or lost captured pose/counters')
    diag=report['lastRendererDiagnostics'];keys(diag,{'extraction','staleCallbacks','open','generation'},'closed renderer diagnostics')
    require(diag['open'] is False and type(diag['staleCallbacks']) is int and diag['staleCallbacks']==0 and integer(diag['generation'],1,10**12),'renderer cleanup/stale callbacks differ')
    return {'status':'constructed_body_light_diagnostic_completed_requires_visual_review','images':images,'naturalVisibilityAcceptance':False,
            'compatibilityAcceptance':False,'performanceAcceptance':False,'gpuCompletionClaimed':False}
