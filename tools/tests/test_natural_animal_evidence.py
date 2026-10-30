"""Synthetic passive receipts with original P26 parents still independently validated."""
import copy
from pathlib import Path
import sys
import unittest
sys.path.insert(0,str(Path(__file__).resolve().parents[1]))
from natural_animal_evidence import (POLICY,PRODUCTION_SHA,FRAMES,COUNTERS,REPORT_BYTES,validate_natural_animal_receipts)
from test_photon_body_minimum_evidence import fixture as p26_fixture

def geometry(vertices):
    box={'available':True,'projectedPoints':vertices,'minimumX':45.,'minimumY':45.,'maximumX':55.,'maximumY':55.,'widthPixels':10.,'heightPixels':10.}
    return {'vertices':vertices,'triangles':vertices//3,'clipDepthConvention':'UNKNOWN','reverseDepth':False,
        'clippingScope':'viewport-planes-only-depth-planes-unavailable','alphaHistogram':{'255':vertices},
        'positiveWVertices':vertices,'zeroWVertices':0,'negativeWVertices':0,'trianglesWithNonpositiveWVertices':0,
        'trianglesWithAllNonpositiveWVertices':0,'positiveWInputPixelBounds':{**box,'partialPositiveWSubset':False,'coversAllInputVertices':True},
        'positiveWInputBoundsCoverAllVertices':True,'nonfinitePositiveWInputProjections':0,'clippedPixelBounds':dict(box),
        'nonEmptyClippedTriangles':vertices//3,'nonprojectableWBoundaryVerticesAfterClipping':0,'nonfiniteClippedProjections':0,
        'planes':{**{name:{'available':True,'outsideVertices':0,'crossingTriangles':0,'entirelyOutsideTriangles':0}
            for name in ('left','right','bottom','top')},'near':{'available':False},'far':{'available':False}},
        'vertexDistances':{'available':True,'reportedDepthFar':100.,'minimum':1.,'maximum':1.,'verticesBeyondReportedDepthFar':0,
            'scope':'camera-relative-vertex-euclidean-distance-not-a-shader-clip-plane'},'gpuCompletionClaimed':False,'pixelVisibilityClaimed':False}

def fixture():
    main=p26_fixture();timestamps={'frames':[{'index':i,'clientTick':2*(i+1),'routeDistance':1.6*(i+1),'file':f'frame-{i:06}.png'} for i in range(320)]}
    roles={'LEGACY':0,'LIT_BODY':54,'ORGANISM_CORE':12,'SOFT_HALO':6}
    actor={'ordinal':0,'id':'17','kind':'fish','lod':'reduced','firstSourceQuad':0,'sourceQuads':12,
        'center':{'x':0.,'y':0.,'z':-1.},'producerRadius':.3,'producerCenterDistance':1.,'actualAcceptedQuads':12,'sourceMinusOutputQuads':0,
        'sourceRoleVertices':roles,'actualOutputRoleVertices':dict(roles),'actualForwardedRoleVertices':{**roles,'SOFT_HALO':0},
        'sourceBodyCurrentEndpoint':geometry(54),'sourceNonGlowAnatomyCurrentEndpoint':geometry(54),
        'actualOutputBody':geometry(54),'actualOutputNonGlowAnatomy':geometry(54),'sourcePoseSha256':'1'*64,
        'actualOutputBodySha256':'2'*64,'actualOutputAnatomySha256':'3'*64,
        'outputAbsenceReason':'unattributed_when_not_observed; source-minus-output is not a known cull cause'}
    samples=[]
    for i,index in enumerate(FRAMES):
        counters=dict.fromkeys(COUNTERS,0);counters.update(generation=i+1,sourcePrefixFaces=12,staleWorld=False)
        samples.append({'frame':index,'clientTick':timestamps['frames'][index]['clientTick'],
            'routeDistanceBlocks':timestamps['frames'][index]['routeDistance'],'file':f'early-native-underwater-frames/frame-{index:06}.png',
            'completedMainFrame':100+i,'generation':i+1,'simulationTick':22+i*40,'graphicsEpoch':0,'partialTicks':.5,
            'camera':{'x':0.,'y':0.,'z':0.,'width':100,'height':100,'depthFar':100.,'depthConvention':'SHADER_DEFINED','reverseDepth':False},
            'cameraSha256':'4'*64,'projectionSha256':'5'*64,'sourceSha256':'6'*64,'sourceAnimalCount':1,'sourceFaceCount':12,
            'actualOuterQuadCalls':12,'sourcePublicationIdentityMatched':True,'worldIdentityMatched':True,'mainTargetIdentityMatched':True,
            'extractionCounters':counters,'animals':[copy.deepcopy(actor)],'sourceProjectionPolicy':'current-tick endpoint vertices with rendered camera; actual output positions include production interpolation',
            'anatomyPolicy':'Non-GLOW materials, including CORE-tagged physical jelly tentacles; BODY measured separately',
            'outputStage':'Actual extraction output before ownership masks; per-role completed forwarded counts recorded separately',
            'shaderNearFarClipAvailable':False,'shaderNearFarClipReason':'actual PreparedFrame depth convention is SHADER_DEFINED; no clip-control guess',
            'largestNonAnimalGlow':[],'admittedNonAnimalGlowFaces':0,'forwardedNonAnimalGlowFaces':0,
            'nonAnimalGlowRankingPolicy':'top-eight-actual-admitted-non-animal-GLOW-source-faces-by-viewport-clipped-positive-W-span-source-ordinal-ties; shader depth/occlusion unknown','status':'available'})
    main['naturalAnimalReceipts']={'schemaVersion':1,'policy':POLICY,'productionJarSha256':PRODUCTION_SHA,
        'status':'completed_inputs_only_requires_visual_review','predeterminedFrames':list(FRAMES),'samples':samples,'worldClosedNormally':True,
        'gpuCompletionClaimed':False,'performanceAcceptance':False,'naturalVisibilityAcceptance':False,'maxAnimals':96,'maxFaces':8192,
        'maxReportBytes':REPORT_BYTES,'sourcePolicy':'ordered-source-ranges-before-image-selection-no-id-collapse',
        'imageBinding':'latest-completed-main-target-before-original-screenshot-request-no-GPU-fence-claim','limits':'geometry inputs only',
        'retainedFrameReferencesCleared':True}
    return main,timestamps

class NaturalReceiptTest(unittest.TestCase):
    def rejected(self,mutate):
        main,timestamps=fixture();mutate(main['naturalAnimalReceipts'],timestamps)
        with self.assertRaises(ValueError):validate_natural_animal_receipts(main,timestamps)
    def test_complete_inputs_do_not_become_visual_pixel_or_gpu_acceptance(self):
        result=validate_natural_animal_receipts(*fixture())
        self.assertEqual(result['samples'],16)
        for key in ('naturalVisualAcceptance','pixelVisibilityClaimed','gpuCompletionClaimed','performanceAcceptance'):self.assertFalse(result[key])
    def test_old_p26_ledger_cannot_be_relabelled_as_new_receipts(self):
        with self.assertRaises(ValueError):validate_natural_animal_receipts(p26_fixture(),{'frames':[]})
        main,timestamps=fixture();main['photonBodyMinimum']['checkpoints'][1]['capturedBodyFloor']=128
        with self.assertRaises(ValueError):validate_natural_animal_receipts(main,timestamps)
    def test_missing_reordered_replaced_stale_or_unknown_inputs_reject(self):
        self.rejected(lambda r,t:r['samples'].pop())
        self.rejected(lambda r,t:r['samples'].reverse())
        self.rejected(lambda r,t:r['samples'][1].update(completedMainFrame=100))
        self.rejected(lambda r,t:r['samples'][1].update(generation=0))
        self.rejected(lambda r,t:r['samples'][0].update(status='unavailable'))
        self.rejected(lambda r,t:r['samples'][0].update(worldIdentityMatched=False))
        self.rejected(lambda r,t:r['samples'][0].update(clientTick=24))
        self.rejected(lambda r,t:t['frames'][10].update(file='replacement.png'))
    def test_ordered_ranges_complete_output_roles_and_alpha_reconcile(self):
        self.rejected(lambda r,t:r['samples'][0]['animals'][0].update(ordinal=1))
        self.rejected(lambda r,t:r['samples'][0]['animals'][0].update(sourceQuads=28))
        self.rejected(lambda r,t:r['samples'][0]['animals'][0]['actualOutputRoleVertices'].update(LIT_BODY=51))
        self.rejected(lambda r,t:r['samples'][0]['animals'][0]['actualForwardedRoleVertices'].update(SOFT_HALO=6))
        self.rejected(lambda r,t:r['samples'][0]['animals'][0]['actualOutputBody']['alphaHistogram'].update({'255':53}))
        self.rejected(lambda r,t:r['samples'][0]['animals'][0].update(outputAbsenceReason='known_fog_cull'))
    def test_unknown_shader_depth_behind_camera_and_scope_cannot_be_forged(self):
        self.rejected(lambda r,t:r['samples'][0].update(shaderNearFarClipAvailable=True))
        self.rejected(lambda r,t:r['samples'][0]['animals'][0]['actualOutputBody']['planes'].update(near={'available':True}))
        self.rejected(lambda r,t:r['samples'][0]['animals'][0]['actualOutputBody'].update(negativeWVertices=3))
        self.rejected(lambda r,t:r['samples'][0]['animals'][0]['actualOutputBody']['positiveWInputPixelBounds'].update(partialPositiveWSubset=True))
        self.rejected(lambda r,t:r.update(gpuCompletionClaimed=True))
        self.rejected(lambda r,t:r.update(retainedFrameReferencesCleared=False))
    def test_duplicate_ids_are_valid_when_ranges_and_ordinals_are_distinct(self):
        main,timestamps=fixture()
        for sample in main['naturalAnimalReceipts']['samples']:
            second=copy.deepcopy(sample['animals'][0]);second.update(ordinal=1,firstSourceQuad=12)
            sample['animals'].append(second);sample.update(sourceAnimalCount=2,sourceFaceCount=24,actualOuterQuadCalls=24)
            sample['extractionCounters']['sourcePrefixFaces']=24
        validate_natural_animal_receipts(main,timestamps)

    def test_non_animal_glow_rows_cannot_steal_an_actor_or_guess_unknown_provenance(self):
        main,timestamps=fixture()
        for sample in main['naturalAnimalReceipts']['samples']:
            sample.update(sourceFaceCount=13,actualOuterQuadCalls=13,admittedNonAnimalGlowFaces=1,forwardedNonAnimalGlowFaces=1)
            sample['extractionCounters']['sourcePrefixFaces']=13
            sample['largestNonAnimalGlow']=[{'sourceOrdinal':12,'material':'GLOW','sourceRole':0,'producerKindAvailable':False,
                'producerKind':'unknown','actualForwarded':True,'rankingSpanPixels':10.,'rankingSpanAvailable':True,
                'actualOutput':geometry(6),'actualOutputSha256':'7'*64}]
        validate_natural_animal_receipts(main,timestamps)
        main['naturalAnimalReceipts']['samples'][0]['largestNonAnimalGlow'][0]['sourceOrdinal']=0
        with self.assertRaises(ValueError):validate_natural_animal_receipts(main,timestamps)
        main['naturalAnimalReceipts']['samples'][0]['largestNonAnimalGlow'][0].update(sourceOrdinal=12,producerKind='plankton')
        with self.assertRaises(ValueError):validate_natural_animal_receipts(main,timestamps)

if __name__=='__main__':unittest.main()
