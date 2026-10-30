"""Finite surface-station fixtures test guards, never natural visual acceptance."""
import copy
from pathlib import Path
import sys
import unittest
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
sys.path.insert(0, str(Path(__file__).resolve().parent))
import satellite_ground_v2_evidence as evidence
import satellite_station_evidence as zenith
import test_satellite_station_evidence as zenith_fixtures


def habitat(mode):
    ocean = mode == 'ocean'
    return {'loaded': True, 'worldSurfaceY': 63 if ocean else 80, 'seaLevel': 63,
        'seafloorY': 38 if ocean else 80, 'biome': 'minecraft:deep_ocean' if ocean else 'minecraft:plains',
        'ocean': ocean, 'deepOcean': ocean, 'waterAtSeaMinus1': ocean,
        'waterAtSeaMinus8': ocean, 'openSky': True, 'footY': 64 if ocean else 80,
        'blockAtFoot': 'minecraft:air'}


def station(mode):
    column = {'x': -639, 'z': -415} if mode == 'land' else {'x': 0, 'z': 0}
    observed = habitat(mode)
    surface = {'mode': mode, 'column': column, 'heightmap': 'WORLD_SURFACE',
        'selection': 'fixed-loaded-column-no-alternate-search',
        'server': observed.copy(), 'client': observed.copy(),
        'routePin': {'status': 'not_applicable_fixed_land_column'} if mode == 'land' else evidence.OCEAN_ROUTE_PIN.copy()}
    surface['client']['seafloorY'] = evidence.CLIENT_SEAFLOOR_UNAVAILABLE.copy()
    return surface, {'foot': {'x': column['x'] + .5, 'y': observed['footY'], 'z': column['z'] + .5},
        'yaw': 0, 'pitch': -35, 'fov': 90, 'worldSeed': '683015', 'worldPreset': 'normal'}


class GroundV2SatelliteEvidenceTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        zenith_fixtures.SatelliteEvidenceTests.setUpClass()
        cls.addClassCleanup(zenith_fixtures.SatelliteEvidenceTests.doClassCleanups)
        cls.root = zenith_fixtures.SatelliteEvidenceTests.root

    def fixture(self, mode):
        report = copy.deepcopy(zenith_fixtures.SatelliteEvidenceTests.report)
        report['policy'] = evidence.POLICY; report['schemaVersion'] = 2
        report['surfaceStation'], report['station'] = station(mode)
        foot = report['station']['foot']
        eye = dict(foot, y=foot['y'] + 1.6200000047684)
        for row in report['rows']:
            row['playerEye'] = eye.copy(); row['renderCamera'] = eye.copy()
            row['renderState']['latestProjection']['camera'] = eye.copy()
        for observation in report['readiness']['observations']:
            observation['playerEye'] = eye.copy(); observation['renderCamera'] = eye.copy()
            observation['projectionCamera'] = eye.copy()
        report['surfaceObservations'] = self.surface_observations(report)
        return report, dict(zenith_fixtures.SatelliteEvidenceTests.expected, stationMode=mode)

    def surface_observations(self, report):
        observations = []
        for tick in range(200, 2401, 200):
            row = report['rows'][tick - 1]; projection = row['renderState']['latestProjection']
            observations.append({'requestedTick': tick, 'requestedSceneTimeSeconds': row['sceneTimeSeconds'],
                'requestedSatelliteSha256': 'f' * 64, 'requestedCameraSha256': projection['cameraSha256'],
                'requestedProjectionSha256': projection['projectionSha256'], 'status': 'available', 'reason': '',
                'sourceSceneTimeSeconds': row['sceneTimeSeconds'], 'sourceSatelliteSha256': 'f' * 64,
                'cameraSha256': projection['cameraSha256'], 'projectionSha256': projection['projectionSha256'],
                'completedWorldFramesAtExtraction': row['renderState']['completedWorldFrames'] + 1,
                'cloudGeometrySha256': 'a' * 64, 'cloudFaceCount': 0, 'points': [],
                'partialTick': .5,
                'terrainOverlap': {'status': 'unavailable_no_native_terrain_depth_readback', 'occlusionAcceptance': False},
                'occlusionAcceptance': False, 'sampleFrameBinding': evidence.SURFACE_FRAME_BINDING})
        return observations

    def validate(self, report, expected):
        with patch.object(zenith, 'png_dimensions', return_value=(1920, 1080)), \
             patch.object(zenith, 'inspect_file', return_value={'metadata_status': 'clean', 'sha256': 'f' * 64}):
            return evidence.validate_satellite_report(report, self.root, expected=expected)

    def test_both_fixed_surface_stations_accept_complete_empty_natural_observations(self):
        for mode in ('land', 'ocean'):
            with self.subTest(mode=mode):
                report, expected = self.fixture(mode)
                result = self.validate(report, expected)
                self.assertEqual(result['realClientTicksValidated'], 2400)
                self.assertFalse(result['naturalPointsObserved'])
                self.assertFalse(result['actualLightPixelsMeasured'])

    def test_old_high_station_and_wrong_mode_cannot_be_relabelled(self):
        report, expected = self.fixture('land')
        report['station'] = copy.deepcopy(zenith_fixtures.SatelliteEvidenceTests.report['station'])
        with self.assertRaises(ValueError): self.validate(report, expected)
        report, expected = self.fixture('land'); expected['stationMode'] = 'ocean'
        with self.assertRaises(ValueError): self.validate(report, expected)
        report, expected = self.fixture('land'); report['policy'] = zenith.POLICY
        with self.assertRaises(ValueError): self.validate(report, expected)

    def test_unknown_terrain_height_disagreement_water_or_route_forgery_rejected(self):
        for kind in ('unloaded', 'height', 'water', 'biome', 'route', 'search', 'air', 'numeric_bool'):
            report, expected = self.fixture('ocean'); surface = report['surfaceStation']
            if kind == 'unloaded': surface['client']['loaded'] = False
            elif kind == 'height': surface['client']['worldSurfaceY'] += 1
            elif kind == 'water': surface['server']['waterAtSeaMinus8'] = False
            elif kind == 'biome': surface['server']['biome'] = 'minecraft:ocean'
            elif kind == 'route': surface['routePin']['station'] = 1
            elif kind == 'search': surface['selection'] = 'searched-nearby-good-satellites'
            elif kind == 'air': surface['client']['blockAtFoot'] = 'minecraft:stone'
            else: surface['client']['deepOcean'] = 1
            with self.subTest(kind=kind), self.assertRaises(ValueError): self.validate(report, expected)

    def test_client_unavailable_height_cannot_be_replaced_with_raw_default_or_fake_server_measurement(self):
        for mode in ('land', 'ocean'):
            for fake in (-64, 0, 89, 38, None, {'available': True, 'reason': evidence.CLIENT_SEAFLOOR_UNAVAILABLE['reason']},
                         {'available': 0, 'reason': evidence.CLIENT_SEAFLOOR_UNAVAILABLE['reason']},
                         {'available': False, 'reason': 'assumed_match'}):
                report, expected = self.fixture(mode); report['surfaceStation']['client']['seafloorY'] = fake
                with self.subTest(mode=mode, fake=fake), self.assertRaises(ValueError): self.validate(report, expected)

    def test_every_other_shared_available_field_still_has_to_match(self):
        report, expected = self.fixture('land')
        for key, replacement in (('biome', 'minecraft:swamp'), ('waterAtSeaMinus1', True),
                                 ('waterAtSeaMinus8', True), ('seaLevel', 62)):
            changed = copy.deepcopy(report); changed['surfaceStation']['client'][key] = replacement
            with self.subTest(key=key), self.assertRaises(ValueError): self.validate(changed, expected)
        report, expected = self.fixture('ocean'); report['surfaceStation']['server']['seafloorY'] = 39
        with self.assertRaises(ValueError): self.validate(report, expected)

    def test_v1_ground_report_is_not_silently_upgraded(self):
        report, expected = self.fixture('land'); report['schemaVersion'] = 1
        with self.assertRaises(ValueError): self.validate(report, expected)
        report, expected = self.fixture('land'); report['policy'] = 'natural-satellite-ground-ocean-station-v1'
        with self.assertRaises(ValueError): self.validate(report, expected)

    def test_surface_camera_stays_predetermined_and_complete120second_window_is_required(self):
        for kind in ('pitch', 'foot', 'eye', 'projection', 'clock', 'defaults'):
            report, expected = self.fixture('land')
            if kind == 'pitch': report['station']['pitch'] = -70
            elif kind == 'foot': report['station']['foot']['y'] += 20
            elif kind == 'eye': report['rows'][500]['playerEye']['y'] += 1
            elif kind == 'projection': report['rows'][10]['renderState']['latestProjection']['projectionSha256'] = '9' * 64
            elif kind == 'clock': report['rows'][100]['sceneTimeSeconds'] += .05
            else: report['expandedSettings']['satelliteTrains'] = False
            with self.subTest(kind=kind), self.assertRaises(ValueError): self.validate(report, expected)

    def test_source_mismatch_missing_samples_or_occlusion_promotion_cannot_pass(self):
        for kind in ('missing', 'schedule', 'source_time', 'source_hash', 'camera', 'frame', 'occlusion', 'terrain', 'fence'):
            report, expected = self.fixture('land'); observation = report['surfaceObservations'][1]
            if kind == 'missing': report['surfaceObservations'].pop()
            elif kind == 'schedule': observation['requestedTick'] += 1
            elif kind == 'source_time': observation['sourceSceneTimeSeconds'] -= .05
            elif kind == 'source_hash': observation['sourceSatelliteSha256'] = '9' * 64
            elif kind == 'camera': observation['cameraSha256'] = '9' * 64
            elif kind == 'frame': observation['completedWorldFramesAtExtraction'] = 0
            elif kind == 'occlusion': observation['occlusionAcceptance'] = True
            elif kind == 'terrain': observation['terrainOverlap']['occlusionAcceptance'] = True
            else: observation['sampleFrameBinding'] = 'gpu-completed-pixel-depth'
            with self.subTest(kind=kind), self.assertRaises(ValueError): self.validate(report, expected)

    def test_explicit_unavailable_cloud_source_keeps_sample_without_promoting_empty_to_zero_overlap(self):
        report, expected = self.fixture('ocean'); observation = report['surfaceObservations'][0]
        observation.update(status='unavailable', reason='matching_extraction_not_observed_before_capture_closed',
            sourceSceneTimeSeconds=0, sourceSatelliteSha256='', cameraSha256='', projectionSha256='',
            completedWorldFramesAtExtraction=0, cloudGeometrySha256='', cloudFaceCount=0)
        observation['partialTick'] = -1
        self.validate(report, expected)
        observation['points'] = [{'invented': 'positive'}]
        with self.assertRaises(ValueError): self.validate(report, expected)

    def test_actual_point_bound_cloud_face_candidates_remain_geometry_evidence(self):
        report, expected = self.fixture('land'); row = report['rows'][199]
        point = {'x': -638.5, 'y': 130., 'z': -400.}
        row.update(satellites=[{'id': 42, 'train': False, 'lights': [
            {'previous': point.copy(), 'position': point.copy(), 'alpha': .8}]}], totalPoints=1, singlePasses=1)
        observed = report['surfaceObservations'][0]; observed['cloudFaceCount'] = 2
        observed['points'] = [{'passId': 42, 'member': 0, 'position': point.copy(),
            'cloudBeforeLightFaces': 1, 'cloudBehindLightFaces': 1,
            'coincidentCloudFaces': 0, 'nearestCloudRayT': 20.}]
        result = self.validate(report, expected)
        self.assertTrue(result['naturalPointsObserved'])
        self.assertFalse(result['actualLightPixelsMeasured'])
        for kind in ('position', 'foreign', 'faces', 'nonfinite'):
            changed = copy.deepcopy(report); candidate = changed['surfaceObservations'][0]['points'][0]
            if kind == 'position': candidate['position']['y'] += 1
            elif kind == 'foreign': candidate['passId'] += 1
            elif kind == 'faces': candidate['cloudBeforeLightFaces'] = 3
            else: candidate['nearestCloudRayT'] = float('inf')
            with self.subTest(kind=kind), self.assertRaises(ValueError): self.validate(changed, expected)


if __name__ == '__main__': unittest.main()
