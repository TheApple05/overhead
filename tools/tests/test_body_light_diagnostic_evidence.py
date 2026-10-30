"""Synthetic six-frame UV2 contracts; never creates a game, shader or production mesh."""
import copy
from pathlib import Path
import sys
import tempfile
import unittest

sys.path.insert(0,str(Path(__file__).resolve().parents[1]))
from body_light_diagnostic_evidence import (ATTRIBUTES, BLOCK_FLOORS, VARIANTS, MIDPOINT_FLOORS, MIDPOINT_VARIANTS, MIDPOINT_POLICY, MIDPOINT_PLAN,
    DISTANCES, POLICY, FRAMING_POLICY, PRODUCTION_SHA256,
    validate_body_light_report)
from test_shader_material_diagnostic_evidence import fixture as material_fixture, anchor_snapshot, png_bytes, QA_SOURCE, QA_CLASS, PACK

def anchor(ticks,active,z):
    row=anchor_snapshot(ticks,active=active);row['target']['z']=z
    for key in ('position','previousPosition','tickPreviousPosition'):row['lastAfter'][key]=dict(row['target'])
    row['lastBefore']=copy.deepcopy(row['lastAfter']);return row

def fixture(root,*,midpoint=False):
    old=material_fixture(root);counts=old['frames'][0]['sourceVertexCounts'];initial=old['framing'];frames=[];stations=[]
    floors=MIDPOINT_FLOORS if midpoint else BLOCK_FLOORS;variants=MIDPOINT_VARIANTS if midpoint else VARIANTS
    assignments=[{'pipeline':f'overhead_qa:pipeline/body_light_{role}_{reverse}','actualProgramValue':program,
        'completedAssignment':True,'reverseDepth':bool(reverse)} for role,program in (('body','ENTITIES_TRANSLUCENT'),('core','EMISSIVE_ENTITIES')) for reverse in (0,1)]
    for camera_index,distance in enumerate(DISTANCES):
        actual=copy.deepcopy(initial['final']);actual['cameraSha256']=('c' if camera_index==0 else 'f')*64
        for key in ('player','eye','camera'):actual[key]['z']=-distance
        actual['renderFrame']=52+camera_index*100
        ready=copy.deepcopy(initial['initialHoldReadiness'])
        for row in ready['observations']:
            row['camera']['z']=row['eye']['z']=-distance;row['renderFrame']+=20+camera_index*100
        stations.append({'policy':FRAMING_POLICY,'distance':distance,'schoolCenter':initial['schoolCenter'],
            'plannedFoot':actual['player'],'previousClosedAnchor':initial['initialPlayerHold'] if camera_index==0 else anchor(100,False,-8),
            'readiness':ready,'actual':actual,'cameraLoadedSourceWater':True,'insideKnownPool':True,'nativeCameraUnmodified':True})
        for light in floors:
            index=len(frames);row=copy.deepcopy(old['frames'][index]);row.pop('haloRoute');row.pop('referenceOriginalSingleCallback');row.pop('payloadSha256');row.pop('roleSha256')
            variant=variants[floors.index(light)]
            row.update(name=f'body-light-{distance}m-{variant.lower()}',distance=distance,bodyLightVariant=variant,bodyBlockFloor=light,bodySkyPolicy='preserve-original',bodyRoute='ENTITIES_TRANSLUCENT',
                coreRoute='EMISSIVE_ENTITIES',haloVisible=False,relativePackedSha256=('a' if camera_index==0 else 'b')*64,packedRoleSha256='b'*64,
                cameraSha256=actual['cameraSha256'],projectionSha256=actual['projectionSha256'],actualCamera=copy.deepcopy(actual),
                playerAnchor=anchor(20+(index%3)*24,True,-distance),extractionDiagnostics=copy.deepcopy(old['extractionDiagnostics']))
            row['worldIdentity']={'qaWorldOrdinal':1,'snapshotMatchesCapturedWorld':True,'activeWorldMatchesCaptured':True}
            row['ownership']['saved']['settingsMatchProductionDefaults']=True
            def audit(count,body):
                hashes={key:('a' if key!='positionSha256' or camera_index==0 else 'b')*64 for key in ATTRIBUTES}
                hashes['lightSha256']=(str(floors.index(light)+1) if body else '4')*64
                return {'vertices':count,'attributeSha256':hashes,'sourceLightDistribution':{'0,240':count-12,'240,240':12} if body else {'240,240':count},
                    'forwardedLightDistribution':({f'{light},240':count-12,'240,240':12} if light<240 else {'240,240':count}) if body else {'240,240':count},
                    'blockLightDeltaDistribution':({'0':count} if light==0 else {'0':12,str(light):count-12}) if body else {'0':count},
                    'sourceAlphaDistribution':{'192':count},'onlyBodyUv2Changed':True}
            row['submission']={'frameSerial':10+index%3,'completedMainCalls':2,
                'actualProgramVertices':{'ENTITIES_TRANSLUCENT':counts['LIT_BODY'],'EMISSIVE_ENTITIES':counts['ORGANISM_CORE']},
                'actualEmitterReturns':{**counts,'SOFT_HALO':0},'bodyAttributes':audit(counts['LIT_BODY'],True),'coreAttributes':audit(counts['ORGANISM_CORE'],False),
                'actualProgramObservation':'completed-assignPipeline-actual-enum-and-owned-render-type-callback-v1',
                'actualPipelines':{'body':'overhead_qa:pipeline/body_light_body_1','core':'overhead_qa:pipeline/body_light_core_1'},
                'shadowCalls':0,'staleCalls':0,'nativeCalls':0,'lodCalls':0,'gpuCompletionClaimed':False,
                'imageFrameBinding':'latest-completed-main-frame-at-capture-no-gpu-fence-claim'}
            row['animalMetrics']=[];first=0
            for ordinal,(quads,corners) in enumerate(((28,96),(12,32),(48,160),(12,32))):
                radius=.1*8/distance
                row['animalMetrics'].append({'rangeOrdinal':ordinal,'firstQuad':first,'quadCount':quads,'bodySourceCorners':corners,
                    'bodyProjectedWidthPixels':radius*1920,'bodyProjectedHeightPixels':radius*1080,'bodyNdcBounds':[-radius,-radius,radius,radius],
                    'minBodyDistance':distance-1,'maxBodyDistance':distance+1,'bodyMinSourceAlpha':192,'bodyMaxSourceAlpha':192,
                    'bodySourceAlphaDistribution':{'192':corners}});first+=quads
            path=root/(row['name']+'.png');path.write_bytes(png_bytes());row['screenshot']=str(path);frames.append(row)
    result={'schemaVersion':1,'policy':MIDPOINT_POLICY if midpoint else POLICY,'status':'captures_completed_requires_visual_review','productionJarSha256':PRODUCTION_SHA256,
        'qaSourceSha256':QA_SOURCE,'qaClassSha256':QA_CLASS,'requestedShaderPack':PACK,'clockPolicy':old['clockPolicy'],
        'sourceScope':'same-complete-original-admitted-animal-world-snapshot-six-images','populationPolicy':old['sourceSelection']['populationPolicy'],
        'bodyInputPolicy':'only-LIT_BODY-block-light-minimum-floor-original-sky-and-other-attributes-preserved',
        'bodyBaselinePolicy':'REFERENCE-is-exact-original-selected-stream-FLOOR12-and-FLOOR15-preserve-already-brighter-inputs' if midpoint
            else 'REFERENCE-is-exact-original-selected-stream-FLOOR8-and-FLOOR15-preserve-already-brighter-inputs',
        'compositingLimitation':'body-and-core-partitioned-between-render-types-same-order-in-all-six-images',
        'waterSurfaceIntegrationTested':False,'naturalVisibilityAcceptance':False,'compatibilityAcceptance':False,'performanceAcceptance':False,
        'gpuCompletionClaimed':False,'worldClosedNormally':True,'frames':frames,'stations':stations,'pipelineAssignments':assignments,
        'sourceSelection':old['sourceSelection'],'worldSourceIdentity':{'sourcePoseSha256':'4'*64,'sourceRoleSha256':'5'*64},
        'initialFraming':{'rawPreHold':initial['rawPreHold'],'readiness':initial['initialHoldReadiness'],'settled':initial['initial']},
        'playerAnchor':anchor(160,False,-12),'cloudOptionSetup':old['cloudOptionSetup'],
        'lastRendererDiagnostics':{'extraction':{},'staleCallbacks':0,'open':False,'generation':10}}
    if midpoint:result['variantPlan']=copy.deepcopy(MIDPOINT_PLAN)
    return result

def validate(report,root,*,midpoint=False):return validate_body_light_report(report,production_sha256=PRODUCTION_SHA256,qa_source_sha256=QA_SOURCE,
    qa_class_sha256=QA_CLASS,requested_shader_pack=PACK,evidence_root=root,midpoint=midpoint)

class BodyLightEvidenceTest(unittest.TestCase):
    def test_explicit_midpoint_v2_does_not_relabel_or_accept_default_v1(self):
        with tempfile.TemporaryDirectory() as temp:
            root=Path(temp).resolve();old=fixture(root);new=fixture(root,midpoint=True)
            validate(old,root);validate(new,root,midpoint=True)
            self.assertEqual(new['frames'][1]['bodyBlockFloor'],192);self.assertEqual(new['frames'][1]['bodyLightVariant'],'FLOOR12')
            with self.assertRaises(ValueError):validate(new,root)
            with self.assertRaises(ValueError):validate(old,root,midpoint=True)
            new['frames'][1]['bodyBlockFloor']=128
            with self.assertRaises(ValueError):validate(new,root,midpoint=True)

    def test_six_original_world_poses_two_distances_three_body_inputs_are_constructed_only(self):
        with tempfile.TemporaryDirectory() as temp:
            root=Path(temp).resolve();report=fixture(root);result=validate(report,root)
            self.assertEqual(result['status'],'constructed_body_light_diagnostic_completed_requires_visual_review')
            self.assertEqual(len(result['images']),6);self.assertFalse(result['naturalVisibilityAcceptance'])
    def test_exact_actual_program_witnesses_returns_and_no_halo_are_required(self):
        with tempfile.TemporaryDirectory() as temp:
            root=Path(temp).resolve();base=fixture(root)
            mutations=[lambda r:r['pipelineAssignments'][0].update(completedAssignment=False),
                lambda r:r['pipelineAssignments'].pop(),lambda r:r['frames'][0]['submission']['actualPipelines'].update(core='unknown'),
                lambda r:r['frames'][0]['submission']['actualEmitterReturns'].update(SOFT_HALO=3),
                lambda r:r['frames'][0]['submission']['actualProgramVertices'].update(EMISSIVE_ENTITIES=0),
                lambda r:r['frames'][0]['submission'].update(staleCalls=1),lambda r:r['frames'][0]['submission'].update(completedMainCalls=1)]
            for mutation in mutations:
                report=copy.deepcopy(base);mutation(report)
                with self.assertRaises(ValueError):validate(report,root)
    def test_only_body_light_changes_and_source_light_is_recorded_exactly(self):
        with tempfile.TemporaryDirectory() as temp:
            root=Path(temp).resolve();base=fixture(root)
            for role,key in (('bodyAttributes','normalSha256'),('bodyAttributes','colorSha256'),('bodyAttributes','uvSha256'),('coreAttributes','lightSha256')):
                report=copy.deepcopy(base);report['frames'][1]['submission'][role]['attributeSha256'][key]='0'*64
                with self.assertRaises(ValueError):validate(report,root)
            for field in ('sourceLightDistribution','forwardedLightDistribution'):
                report=copy.deepcopy(base);report['frames'][1]['submission']['bodyAttributes'][field]={'240,240':480}
                with self.assertRaises(ValueError):validate(report,root)
    def test_camera_framing_height_source_and_live_clock_cannot_drift(self):
        with tempfile.TemporaryDirectory() as temp:
            root=Path(temp).resolve();base=fixture(root)
            mutations=[lambda r:r['stations'][1].update(distance=10),lambda r:r['stations'][1]['actual']['eye'].update(y=78.4),
                lambda r:r['frames'][3].update(sourcePoseSha256='0'*64),lambda r:r['frames'][1].update(relativePackedSha256='0'*64),
                lambda r:r['frames'][3]['shaderClock'].update(frameTimeCounter=1),lambda r:r['initialFraming']['readiness']['observations'][1].update(clientTick=11),
                lambda r:r['frames'][0]['sourceValidation'].update(sourceWater=False)]
            for mutation in mutations:
                report=copy.deepcopy(base);mutation(report)
                with self.assertRaises(ValueError):validate(report,root)
    def test_complete_topologies_projected_body_metrics_and_cleanup_are_required(self):
        with tempfile.TemporaryDirectory() as temp:
            root=Path(temp).resolve();base=fixture(root)
            mutations=[lambda r:r['frames'][0]['animalMetrics'].pop(),lambda r:r['frames'][0]['animalMetrics'][0].update(bodyProjectedWidthPixels=0),
                lambda r:r['sourceSelection'].update(originalReadBudget=768),lambda r:r['sourceSelection']['topologyCases']['jelly_detailed'].update(animals=0),
                lambda r:r['frames'][0]['extractionDiagnostics'].update(actualVertices=594),lambda r:r.update(worldClosedNormally=False),
                lambda r:r['cloudOptionSetup'].update(restoredFinally=False),lambda r:r['playerAnchor'].update(active=True),
                lambda r:r.update(naturalVisibilityAcceptance=True),lambda r:r['frames'][0]['ownership']['effective'].update(nativeCloudSetting='OFF')]
            for mutation in mutations:
                report=copy.deepcopy(base);mutation(report)
                with self.assertRaises(ValueError):validate(report,root)

    def test_completed_frame_serial_advances_per_station_and_may_reset_between_stations(self):
        with tempfile.TemporaryDirectory() as temp:
            root=Path(temp).resolve();base=fixture(root);validate(base,root)
            self.assertLess(base['frames'][3]['submission']['frameSerial'],base['frames'][2]['submission']['frameSerial'])
            for index,value in ((1,10),(2,9),(4,10),(5,9)):
                report=copy.deepcopy(base);report['frames'][index]['submission']['frameSerial']=value
                with self.assertRaises(ValueError):validate(report,root)

    def test_each_closed_station_anchor_contains_its_last_capture_pose_and_counters(self):
        with tempfile.TemporaryDirectory() as temp:
            root=Path(temp).resolve();base=fixture(root)
            for station_index in (0,1):
                for counter in ('endClientTicks','immediateApplications','poseCorrections','maxPositionCorrection','maxVelocity'):
                    report=copy.deepcopy(base);closed=report['stations'][1]['previousClosedAnchor'] if station_index==0 else report['playerAnchor']
                    captured=report['frames'][station_index*3+2]['playerAnchor'];closed[counter]=captured[counter]-1 if counter not in ('maxPositionCorrection','maxVelocity') else 0
                    with self.assertRaises(ValueError):validate(report,root)
                report=copy.deepcopy(base);closed=report['stations'][1]['previousClosedAnchor'] if station_index==0 else report['playerAnchor']
                closed['yaw']+=1
                with self.assertRaises(ValueError):validate(report,root)

if __name__=='__main__':unittest.main()
