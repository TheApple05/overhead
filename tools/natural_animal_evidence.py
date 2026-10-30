"""Strict passive P26 input receipts; never a pixel, occlusion, fog, performance or visual pass."""
from __future__ import annotations
import json
import math
from photon_body_minimum_evidence import validate_photon_body_minimum, PRODUCTION_SHA
from shader_compatibility_evidence import exact_keys, require, sha256_value

POLICY='p26-natural-ordered-animal-completed-frame-input-receipts-v1'
FRAMES=tuple(range(10,311,20))
ROLES=('LEGACY','LIT_BODY','ORGANISM_CORE','SOFT_HALO')
REPORT_BYTES=8*1024*1024
SAMPLE_KEYS=('frame','clientTick','routeDistanceBlocks','file','completedMainFrame','generation','simulationTick',
    'graphicsEpoch','partialTicks','camera','cameraSha256','projectionSha256','sourceSha256','sourceAnimalCount',
    'sourceFaceCount','actualOuterQuadCalls','sourcePublicationIdentityMatched','worldIdentityMatched',
    'mainTargetIdentityMatched','extractionCounters','animals','sourceProjectionPolicy','anatomyPolicy','outputStage',
    'shaderNearFarClipAvailable','shaderNearFarClipReason','largestNonAnimalGlow','admittedNonAnimalGlowFaces',
    'forwardedNonAnimalGlowFaces','nonAnimalGlowRankingPolicy','status')
ANIMAL_KEYS=('ordinal','id','kind','lod','firstSourceQuad','sourceQuads','center','producerRadius','producerCenterDistance',
    'actualAcceptedQuads','sourceMinusOutputQuads','sourceRoleVertices','actualOutputRoleVertices','actualForwardedRoleVertices',
    'sourceBodyCurrentEndpoint','sourceNonGlowAnatomyCurrentEndpoint','actualOutputBody','actualOutputNonGlowAnatomy',
    'sourcePoseSha256','actualOutputBodySha256','actualOutputAnatomySha256','outputAbsenceReason')
SUMMARY_KEYS=('vertices','triangles','clipDepthConvention','reverseDepth','clippingScope','alphaHistogram',
    'positiveWVertices','zeroWVertices','negativeWVertices','trianglesWithNonpositiveWVertices',
    'trianglesWithAllNonpositiveWVertices','positiveWInputPixelBounds','positiveWInputBoundsCoverAllVertices',
    'nonfinitePositiveWInputProjections','clippedPixelBounds','nonEmptyClippedTriangles',
    'nonprojectableWBoundaryVerticesAfterClipping','nonfiniteClippedProjections','planes','vertexDistances',
    'gpuCompletionClaimed','pixelVisibilityClaimed')
COUNTERS=('generation','sourcePrefixFaces','groupsTested','groupsRejected','facesRejectedByGroups','unknownBoundsGroups',
    'invalidMetadataBatches','animalsRejectedBySourceCap','animalsRejectedByOutputBudget',
    'facesDeliveredToInterpolation','interpolatedVertices','staleWorld')

def integer(value,low=0,high=1_000_000_000_000):
    require(type(value) is int and low<=value<=high,'bounded actual integer required')

def finite(value,low=-math.inf,high=math.inf):
    require(type(value) in (int,float) and math.isfinite(value) and low<=value<=high,'finite actual scalar required')

def xyz(value):
    exact_keys(value,('x','y','z'),'actual immutable position')
    for number in value.values():finite(number)

def role_counts(value):
    exact_keys(value,ROLES,'ordered source/output role counts')
    for count in value.values():integer(count,0,8192*6);require(count%6==0,'complete original quad counts required')

def bounds(value,*,input_bounds=False):
    require(isinstance(value,dict) and type(value.get('available')) is bool,'explicit geometric bounds availability required')
    keys={'available','projectedPoints'}
    if value['available']:keys|={'minimumX','minimumY','maximumX','maximumY','widthPixels','heightPixels'}
    else:keys|={'unavailableReason'}
    if input_bounds:keys|={'partialPositiveWSubset','coversAllInputVertices'}
    exact_keys(value,keys,'precisely named geometric bounds')
    integer(value['projectedPoints'],0,8192*6*12)
    if value['available']:
        for key in keys-{'available','projectedPoints','partialPositiveWSubset','coversAllInputVertices'}:finite(value[key])
        require(value['minimumX']<=value['maximumX'] and value['minimumY']<=value['maximumY']
            and math.isclose(value['widthPixels'],value['maximumX']-value['minimumX'],abs_tol=1e-6)
            and math.isclose(value['heightPixels'],value['maximumY']-value['minimumY'],abs_tol=1e-6),'geometric bounds dimensions differ')
    else:require(isinstance(value['unavailableReason'],str) and 0<len(value['unavailableReason'])<=128,'explicit unavailable geometric bounds reason required')
    if input_bounds:
        require(type(value['partialPositiveWSubset']) is bool and type(value['coversAllInputVertices']) is bool
            and not(value['partialPositiveWSubset'] and value['coversAllInputVertices']),'mixed/behind vertices cannot claim complete unclipped input bounds')

def summary(value,vertices,reverse):
    exact_keys(value,SUMMARY_KEYS,'actual immutable source/output geometry summary')
    integer(value['vertices'],0,8192*6);integer(value['triangles'],0,8192*2)
    require(value['vertices']==vertices and value['triangles']==vertices//3 and vertices%3==0
        and value['clipDepthConvention']=='UNKNOWN' and value['reverseDepth'] is reverse
        and value['clippingScope']=='viewport-planes-only-depth-planes-unavailable'
        and value['gpuCompletionClaimed'] is False and value['pixelVisibilityClaimed'] is False,'summary omitted geometry or guessed shader depth/pixels')
    alpha=value['alphaHistogram'];require(isinstance(alpha,dict) and len(alpha)<=256,'bounded original alpha histogram required')
    for key,count in alpha.items():
        require(isinstance(key,str) and key.isdigit() and str(int(key))==key and 0<=int(key)<=255,'unknown alpha bin')
        integer(count,1,8192*6)
    require(sum(alpha.values())==vertices,'alpha histogram does not cover actual vertices')
    for key in ('positiveWVertices','zeroWVertices','negativeWVertices','trianglesWithNonpositiveWVertices',
                'trianglesWithAllNonpositiveWVertices','nonfinitePositiveWInputProjections','nonEmptyClippedTriangles',
                'nonprojectableWBoundaryVerticesAfterClipping','nonfiniteClippedProjections'):integer(value[key],0,8192*6*12)
    require(value['positiveWVertices']+value['zeroWVertices']+value['negativeWVertices']==vertices,'W classification omitted vertices')
    bounds(value['positiveWInputPixelBounds'],input_bounds=True);bounds(value['clippedPixelBounds'])
    cover=vertices>0 and value['positiveWVertices']==vertices and value['nonfinitePositiveWInputProjections']==0
    require(value['positiveWInputBoundsCoverAllVertices'] is cover
        and value['positiveWInputPixelBounds']['coversAllInputVertices'] is cover,'positive-W subset relabeled as full input bounds')
    partial=0<value['positiveWVertices']<vertices
    require(value['positiveWInputPixelBounds']['partialPositiveWSubset'] is partial,'mixed/behind subset flag differs')
    exact_keys(value['planes'],('left','right','bottom','top','near','far'),'geometric plane availability')
    for name,plane in value['planes'].items():
        if name in ('near','far'):require(plane=={'available':False},'shader-defined near/far planes were guessed')
        else:
            exact_keys(plane,('available','outsideVertices','crossingTriangles','entirelyOutsideTriangles'),'viewport plane receipt')
            require(plane['available'] is True,'viewport plane unavailable')
            for key in ('outsideVertices','crossingTriangles','entirelyOutsideTriangles'):integer(plane[key],0,vertices)
    distances=value['vertexDistances'];keys={'available','reportedDepthFar','verticesBeyondReportedDepthFar','scope'}
    if vertices:keys|={'minimum','maximum'}
    exact_keys(distances,keys,'Euclidean distance scalar, not a shader clip claim')
    require(distances['available'] is (vertices>0) and distances['scope']=='camera-relative-vertex-euclidean-distance-not-a-shader-clip-plane','distance scope differs')
    finite(distances['reportedDepthFar'],0);integer(distances['verticesBeyondReportedDepthFar'],0,vertices)
    if vertices:finite(distances['minimum'],0);finite(distances['maximum'],distances['minimum'])

def validate_natural_animal_receipts(main,timestamps,*,body_maximum=False,natural_arrival=False):
    require(type(body_maximum) is bool and type(natural_arrival) is bool and not(body_maximum and natural_arrival),
            'explicit receipt selectors must be exclusive booleans')
    sha,policy=PRODUCTION_SHA,POLICY
    if natural_arrival:
        from natural_arrival_evidence import validate_natural_arrival,PRODUCTION_SHA as arrival_sha,RECEIPT_POLICY
        validate_natural_arrival(main);sha,policy=arrival_sha,RECEIPT_POLICY
    elif body_maximum:
        from photon_body_maximum_evidence import validate_photon_body_maximum,PRODUCTION_SHA as maximum_sha,RECEIPT_POLICY
        validate_photon_body_maximum(main);sha,policy=maximum_sha,RECEIPT_POLICY
    else:validate_photon_body_minimum(main)
    ledger=main.get('naturalAnimalReceipts')
    exact_keys(ledger,('schemaVersion','policy','productionJarSha256','status','predeterminedFrames','samples','worldClosedNormally',
        'gpuCompletionClaimed','performanceAcceptance','naturalVisibilityAcceptance','maxAnimals','maxFaces','maxReportBytes',
        'sourcePolicy','imageBinding','limits','retainedFrameReferencesCleared'),'complete explicit passive diagnostic')
    integer(ledger['schemaVersion'],1,1)
    require(ledger['schemaVersion']==1 and ledger['policy']==policy and ledger['productionJarSha256']==sha
        and ledger['status']=='completed_inputs_only_requires_visual_review' and ledger['predeterminedFrames']==list(FRAMES)
        and ledger['worldClosedNormally'] is True and ledger['retainedFrameReferencesCleared'] is True
        and all(ledger[k] is False for k in ('gpuCompletionClaimed','performanceAcceptance','naturalVisibilityAcceptance'))
        and ledger['maxAnimals']==96 and ledger['maxFaces']==8192 and ledger['maxReportBytes']==REPORT_BYTES,'passive diagnostic identity/limits/lifecycle differ')
    require(len(json.dumps(ledger,ensure_ascii=False).encode())<=REPORT_BYTES,'scalar receipt report exceeds bound')
    require(ledger['sourcePolicy']=='ordered-source-ranges-before-image-selection-no-id-collapse'
        and ledger['imageBinding']=='latest-completed-main-target-before-original-screenshot-request-no-GPU-fence-claim','source/frame binding policy differs')
    frames=timestamps.get('frames');require(isinstance(frames,list) and len(frames)==320,'complete original recording timestamp inventory required')
    for index,frame in enumerate(frames):
        require(frame.get('index')==index and frame.get('clientTick')==2*(index+1)
            and frame.get('file')==f'frame-{index:06}.png','timestamp frame/tick/file identity differs')
    samples=ledger['samples'];require(isinstance(samples,list) and len(samples)==16,'all predetermined receipts required')
    previous_serial=previous_generation=previous_epoch=previous_tick=-1
    for sample,index in zip(samples,FRAMES,strict=True):
        exact_keys(sample,SAMPLE_KEYS,'exact predetermined completed-frame input receipt')
        require(sample['status']=='available' and sample['frame']==index and sample['clientTick']==frames[index]['clientTick']
            and sample['file']==f'early-native-underwater-frames/frame-{index:06}.png'
            and sample['routeDistanceBlocks']==frames[index]['routeDistance'],'missing, replaced or unavailable predetermined receipt')
        integer(sample['completedMainFrame'],previous_serial+1);integer(sample['generation'],previous_generation)
        integer(sample['graphicsEpoch'],previous_epoch);integer(sample['simulationTick'],previous_tick)
        previous_serial,previous_generation,previous_epoch,previous_tick=(sample[k] for k in ('completedMainFrame','generation','graphicsEpoch','simulationTick'))
        finite(sample['partialTicks']);integer(sample['sourceAnimalCount'],0,96);integer(sample['sourceFaceCount'],0,8192);integer(sample['actualOuterQuadCalls'],0,8192)
        require(all(sample[k] is True for k in ('sourcePublicationIdentityMatched','worldIdentityMatched','mainTargetIdentityMatched')),'actual source/world/target mismatch')
        for key in ('cameraSha256','projectionSha256','sourceSha256'):require(sha256_value(sample[key]),'missing raw input hash')
        camera=sample['camera'];exact_keys(camera,('x','y','z','width','height','depthFar','depthConvention','reverseDepth'),'copied actual rendered camera')
        xyz({k:camera[k] for k in ('x','y','z')});integer(camera['width'],1,32768);integer(camera['height'],1,32768);finite(camera['depthFar'],0)
        require(camera['depthConvention']=='SHADER_DEFINED' and type(camera['reverseDepth']) is bool
            and sample['shaderNearFarClipAvailable'] is False and 'SHADER_DEFINED' in sample['shaderNearFarClipReason'],'shader clip availability differs')
        exact_keys(sample['extractionCounters'],COUNTERS,'actual extraction counters')
        for key,value in sample['extractionCounters'].items():
            if key=='staleWorld':require(value is False,'stale extraction')
            else:integer(value)
        require(sample['extractionCounters']['generation']==sample['generation']
            and sample['extractionCounters']['sourcePrefixFaces']==sample['sourceFaceCount'],'counter/source generation or face-prefix mismatch')
        animals=sample['animals'];require(isinstance(animals,list) and len(animals)==sample['sourceAnimalCount'],'ordered producer animal rows omitted')
        end=0
        for ordinal,animal in enumerate(animals):
            exact_keys(animal,ANIMAL_KEYS,'ordered actor source/output receipt')
            integer(animal['ordinal'],0,95)
            require(animal['ordinal']==ordinal and animal['kind'] in ('fish','jelly') and animal['lod'] in ('reduced','detailed')
                and isinstance(animal['id'],str) and len(animal['id'])<=20,'actor ordinal/kind/topology differs')
            require(animal['id'].lstrip('-').isdigit() and str(int(animal['id']))==animal['id']
                and -(2**63)<=int(animal['id'])<2**63,'producer ID is not a copied canonical long')
            expected={('fish','reduced'):(9,2,1),('fish','detailed'):(22,4,2),('jelly','reduced'):(6,4,2),('jelly','detailed'):(22,24,2)}[animal['kind'],animal['lod']]
            count=sum(expected);require(animal['sourceQuads']==count,'actual topology count differs')
            integer(animal['firstSourceQuad'],end,sample['sourceFaceCount']);end=animal['firstSourceQuad']+count
            require(end<=sample['sourceFaceCount'],'source range incomplete')
            xyz(animal['center']);finite(animal['producerRadius'],0);finite(animal['producerCenterDistance'],0)
            require(math.isclose(animal['producerCenterDistance'],math.dist([camera[k] for k in ('x','y','z')],[animal['center'][k] for k in ('x','y','z')]),abs_tol=1e-7),'producer center distance differs from actual camera')
            source,output,forwarded=(animal[k] for k in ('sourceRoleVertices','actualOutputRoleVertices','actualForwardedRoleVertices'))
            for values in (source,output,forwarded):role_counts(values)
            integer(animal['actualAcceptedQuads'],0,count);integer(animal['sourceMinusOutputQuads'],0,count)
            require(source==dict(zip(ROLES,(0,expected[0]*6,expected[1]*6,expected[2]*6),strict=True)),'source role/material topology signature differs')
            require(all(output[r]<=source[r] for r in ROLES) and forwarded=={**output,'SOFT_HALO':0},'actual complete admitted/forwarded role counts differ')
            require(animal['actualAcceptedQuads']==sum(output.values())//6 and animal['sourceMinusOutputQuads']==count-animal['actualAcceptedQuads'],'admission loss counts differ')
            for prefix,counts in (('source',source),('actualOutput',output)):
                key='sourceBodyCurrentEndpoint' if prefix=='source' else 'actualOutputBody';summary(animal[key],counts['LIT_BODY'],camera['reverseDepth'])
                key='sourceNonGlowAnatomyCurrentEndpoint' if prefix=='source' else 'actualOutputNonGlowAnatomy'
                n=animal[key]['vertices'];integer(n,counts['LIT_BODY'],sum(counts.values())-counts['SOFT_HALO']);require(n%6==0,'partial physical anatomy quad')
                summary(animal[key],n,camera['reverseDepth'])
            for key in ('sourcePoseSha256','actualOutputBodySha256','actualOutputAnatomySha256'):require(sha256_value(animal[key]),'missing actual source/output hash')
            require(animal['outputAbsenceReason'].startswith('unattributed_when_not_observed'),'output absence presented as a known cull cause')
        glows=sample['largestNonAnimalGlow'];require(isinstance(glows,list) and len(glows)<=8,'non-animal glow receipt bound exceeded')
        integer(sample['admittedNonAnimalGlowFaces'],0,8192);integer(sample['forwardedNonAnimalGlowFaces'],0,sample['admittedNonAnimalGlowFaces'])
        require(len(glows)==min(8,sample['admittedNonAnimalGlowFaces']),'top-eight glow rows omitted or added')
        require(sum(a['actualAcceptedQuads'] for a in animals)+sample['admittedNonAnimalGlowFaces']<=sample['actualOuterQuadCalls'],
                'actor/glow admission exceeds actual observed complete-quad calls')
        order=[];seen=set()
        for glow in glows:
            exact_keys(glow,('sourceOrdinal','material','sourceRole','producerKindAvailable','producerKind','actualForwarded',
                'rankingSpanPixels','rankingSpanAvailable','actualOutput','actualOutputSha256'),'admitted non-animal GLOW receipt')
            integer(glow['sourceOrdinal'],0,sample['sourceFaceCount']-1);integer(glow['sourceRole'],0,3)
            require(glow['sourceOrdinal'] not in seen and not any(a['firstSourceQuad']<=glow['sourceOrdinal']<a['firstSourceQuad']+a['sourceQuads'] for a in animals),'actor or duplicated face entered non-animal receipt');seen.add(glow['sourceOrdinal'])
            require(glow['material']=='GLOW' and type(glow['producerKindAvailable']) is bool
                and isinstance(glow['producerKind'],str) and 0<len(glow['producerKind'])<=64
                and (glow['producerKindAvailable'] or glow['producerKind']=='unknown')
                and glow['actualForwarded'] is (glow['sourceRole']!=3),'glow producer/forwarded provenance guessed')
            summary(glow['actualOutput'],6,camera['reverseDepth']);require(sha256_value(glow['actualOutputSha256']),'glow actual output hash missing')
            b=glow['actualOutput']['clippedPixelBounds'];require(glow['rankingSpanAvailable'] is b['available'],'glow rank uses unavailable projection')
            score=max(b['widthPixels'],b['heightPixels']) if b['available'] else 0
            require(glow['rankingSpanPixels']==score,'glow ranking span differs from actual projection');order.append((-score,glow['sourceOrdinal']))
        require(order==sorted(order),'top glow ranking order differs')
    return {'status':'passive_inputs_completed_requires_visual_and_causal_review','samples':16,
        'naturalVisualAcceptance':False,'pixelVisibilityClaimed':False,'gpuCompletionClaimed':False,'performanceAcceptance':False}
