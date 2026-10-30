"""Explicit P26 actual callback and returned-UV2 witness; never a visual, GPU or compatibility pass."""
from __future__ import annotations
from shader_compatibility_evidence import CHECKPOINTS, exact_keys, require
from photon_presentation_evidence import validate_photon_presentation, EXPECTED_POLICY as P25_POLICY, counts

PRODUCTION_SHA='dcc4c603b8492ef01a11952b7250490a51f9667a0475c9ab15e506710e9ca5be'
PRESENTATION_POLICY='photon-p26-observed-program-selected-body-minimum-v1'
POLICY='actual-p26-body-callback-captured-floor-returned-uv2-v1'
EXPECTED_POLICY={**P25_POLICY,'bodyBlockLightFloor':192}
ROLES=('LEGACY','LIT_BODY','ORGANISM_CORE','SOFT_HALO')
COUNTERS=('bodyCallbacks','bodyCallbackReturns','bodyEmitterReturns','uv2Calls','bodyVertices','legacyVertices',
          'coreVertices','haloVertices','shadowCallbacks','staleCallbacks','failedStreams')
HISTOGRAMS=('sourceUv2','forwardedUv2','blockDeltas')

def histogram(value,*,deltas=False):
    exact_keys(value,ROLES,'P26 original/forwarded role histograms')
    for role,entries in value.items():
        require(isinstance(entries,dict) and len(entries)<=(16 if deltas else 256),'bounded scalar UV2 bins required')
        for pair,count in entries.items():
            require(isinstance(pair,str) and type(count) is int and 0<count<=1_000_000_000_000 and count%3==0,'complete actual triangle UV2 counts required')
            parts=pair.split(',');require(len(parts)==(1 if deltas else 2)
                and all(p.isdigit() and str(int(p))==p and 0<=int(p)<=240 and int(p)%16==0 for p in parts),'unknown UV2/delta bin')

def floor_contract(source,forwarded,deltas,*,floor=192):
    histogram(source);histogram(forwarded);histogram(deltas,deltas=True)
    for role in ROLES:
        expected={};changes={}
        for pair,vertices in source[role].items():
            block,sky=map(int,pair.split(','));out=max(block,floor) if role=='LIT_BODY' else block
            key=f'{out},{sky}';expected[key]=expected.get(key,0)+vertices
            change=str(out-block);changes[change]=changes.get(change,0)+vertices
        require(forwarded[role]==expected and deltas[role]==changes,'actual UV2 changed original sky/brighter inputs/non-BODY or missed captured floor192')

def difference(now,old):
    return {role:{key:value-old[role].get(key,0) for key,value in now[role].items() if value-old[role].get(key,0)>0} for role in ROLES}

def validate_photon_body_minimum(main):
    # The default P25 entry remains exact. This explicit selector alone opts into the new pinned policy.
    return _validate_body(main,body_maximum=False)

def _validate_body(main,*,body_maximum,natural_arrival=False):
    require(type(body_maximum) is bool and type(natural_arrival) is bool and not(body_maximum and natural_arrival),
            'explicit candidate selectors must be exclusive booleans')
    sha,policy,floor,key=PRODUCTION_SHA,POLICY,192,'photonBodyMinimum'
    if body_maximum:
        from photon_body_maximum_evidence import PRODUCTION_SHA as maximum_sha,POLICY as maximum_policy
        sha,policy,floor,key=maximum_sha,maximum_policy,240,'photonBodyMaximum'
    if natural_arrival:
        from natural_arrival_evidence import PRODUCTION_SHA as arrival_sha,POLICY as arrival_policy
        sha,policy,floor,key=arrival_sha,arrival_policy,240,'photonNaturalArrival'
    require(not any(other in main for other in ('photonBodyMinimum','photonBodyMaximum','photonNaturalArrival') if other!=key),
            'candidate witness keys must not coexist')
    result=validate_photon_presentation(main,body_minimum=not(body_maximum or natural_arrival),
            body_maximum=body_maximum,natural_arrival=natural_arrival)
    ledger=main.get(key)
    exact_keys(ledger,{'schemaVersion','policy','status','productionJarSha256','checkpoints','worldClosedNormally',
                       'gpuCompletionClaimed','performanceAcceptance'},'P26 actual body witness ledger')
    require(type(ledger['schemaVersion']) is int and ledger['schemaVersion']==1 and ledger['policy']==policy
        and ledger['status']=='actual_body_floor_observed_requires_natural_visual_review'
        and ledger['productionJarSha256']==sha and ledger['worldClosedNormally'] is True
        and ledger['gpuCompletionClaimed'] is False and ledger['performanceAcceptance'] is False,'P26 witness identity/normal close/scope differs')
    points=ledger['checkpoints'];require(isinstance(points,list) and len(points)==6,'all six natural/constructed P26 boundaries required')
    for index,(point,name,base) in enumerate(zip(points,CHECKPOINTS,main['photonPresentation']['checkpoints'])):
        exact_keys(point,{'name','counters','phaseDelta','capturedBodyFloor','sourceUv2','forwardedUv2','blockDeltas',
                         'sourceUv2Delta','forwardedUv2Delta','blockDeltasDelta'},'P26 exact observed stream checkpoint')
        require(point['name']==name and type(point['capturedBodyFloor']) is int and point['capturedBodyFloor']==floor,'actual callback/captured policy floor missing')
        counts(point['counters'],COUNTERS);counts(point['phaseDelta'],COUNTERS)
        floor_contract(point['sourceUv2'],point['forwardedUv2'],point['blockDeltas'],floor=floor)
        floor_contract(point['sourceUv2Delta'],point['forwardedUv2Delta'],point['blockDeltasDelta'],floor=floor)
        values=point['counters']
        require(sum(sum(bins.values()) for bins in point['forwardedUv2'].values())==values['uv2Calls']
            and sum(point['forwardedUv2']['LIT_BODY'].values())==values['bodyVertices']
            and sum(point['forwardedUv2']['LEGACY'].values())==values['legacyVertices']
            and not point['forwardedUv2']['ORGANISM_CORE'] and not point['forwardedUv2']['SOFT_HALO'],'UV2 witnesses omit/duplicate actual returned vertices or cross material routes')
        if index:
            previous=points[index-1]
            require(all(values[k]>=previous['counters'][k] for k in COUNTERS),'P26 counters decreased')
            for family in HISTOGRAMS:
                require(all(point[family][role].get(key,0)>=value for role,entries in previous[family].items() for key,value in entries.items()),'P26 source/actual UV2 bins decreased')
        if index%2==0:
            require(not any(point['phaseDelta'].values()) and all(not bins for family in HISTOGRAMS for bins in point[family+'Delta'].values()),'nonzero P26 start delta')
            continue
        start=points[index-1];delta=point['phaseDelta']
        require(all(delta[key]==values[key]-start['counters'][key] for key in COUNTERS),'P26 callback/return phase delta differs')
        for family in HISTOGRAMS:require(point[family+'Delta']==difference(point[family],start[family]),'P26 actual UV2 phase histogram disagrees with original completed events')
        require(delta['bodyCallbacks']>0 and delta['bodyCallbacks']==delta['bodyCallbackReturns']==delta['bodyEmitterReturns']
            and delta['bodyVertices']>0 and delta['uv2Calls']==delta['bodyVertices']+delta['legacyVertices']
            and all(delta[key]==0 for key in ('coreVertices','haloVertices','shadowCallbacks','staleCallbacks','failedStreams')),'missing body callbacks/actual returned UV2 or invalid scope/lifecycle')
        require(all(base['phaseDelta'][key]==0 for key in ('legacyCallbacks','shadowCallbacks','staleCallbacks')),
                'P26 observed an unselected, shadow or stale body/core callback')
        require(delta['bodyVertices']==base['programRoleDelta']['ENTITIES_TRANSLUCENT:LIT_BODY']
            and delta['legacyVertices']==base['programRoleDelta']['ENTITIES_TRANSLUCENT:LEGACY']
            and delta['bodyEmitterReturns']<base['phaseDelta']['selectedEntityCalls'],'new callback/UV2 witnesses disagree with actual assigned program/role/return evidence')
    return {**result,'actualCapturedBodyFloor':floor,'actualForwardedUv2Observed':True,
            'naturalVisualAcceptance':False,'compatibilityAcceptance':False,'performanceAcceptance':False,'gpuCompletionClaimed':False}
