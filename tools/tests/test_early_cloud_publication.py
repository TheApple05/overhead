"""Synthetic cloud observer contracts; never launch Java, Minecraft, or native profilers."""
import copy
from pathlib import Path
import sys
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from early_cloud_publication import (CLOUD_PUBLICATION_JAR_SHA256, METRICS, STAGES,
                                     validate_cloud_publication_report)
import test_controlled_ocean_qa as fixtures


def report():
    return {'cloudPublicationStages': fixtures.cloud_publication_fixture()}


def validate(value, **overrides):
    return validate_cloud_publication_report(value, **{
        'requested': True, 'mode': 'allocation', 'production_jar_sha256': CLOUD_PUBLICATION_JAR_SHA256, **overrides})


class CloudPublicationGuardTests(unittest.TestCase):
    def test_complete_bounded_outer_stages_are_accepted_without_input_aliases_or_acceptance(self):
        value = report(); before = copy.deepcopy(value)
        actual = validate(value)
        self.assertEqual(before, value)
        self.assertEqual({'publish': 2, 'shapedMesh': 2, 'closeDiagonalContacts': 4,
                          'unitFaces': 4, 'columnDepth': 2}, actual['stageCalls'])
        value['cloudPublicationStages']['stages']['publish']['calls'] = 9
        self.assertEqual(2, actual['stageCalls']['publish'])
        self.assertNotIn('performanceAcceptance', actual)

    def test_default_old_jars_need_no_new_abi_but_unrequested_record_is_rejected(self):
        for jar in ('0' * 64, '5' * 64, '9' * 64, CLOUD_PUBLICATION_JAR_SHA256):
            self.assertIsNone(validate({}, requested=False, production_jar_sha256=jar))
        for requested, mode, jar in ((False, 'allocation', CLOUD_PUBLICATION_JAR_SHA256),
                (True, 'timing', CLOUD_PUBLICATION_JAR_SHA256),
                (True, 'detail-probe', CLOUD_PUBLICATION_JAR_SHA256),
                (True, 'allocation', '0' * 64), ('true', 'allocation', CLOUD_PUBLICATION_JAR_SHA256)):
            with self.subTest(requested=requested, mode=mode, jar=jar):
                with self.assertRaises(ValueError):
                    validate(report(), requested=requested, mode=mode, production_jar_sha256=jar)
        with self.assertRaises(ValueError): validate({})

    def test_exact_active_route_and_abi_proof_are_mandatory(self):
        mutations = (
            lambda d: d.update(policy='cloud-publication-unverified'),
            lambda d: d.update(status='performance_pass'),
            lambda d: d.update(productionJarSha256='0' * 64),
            lambda d: d.update(started=False), lambda d: d.update(stopped=False),
            lambda d: d.update(balanced=False), lambda d: d.update(routeTicks=639),
            lambda d: d.update(invariantViolations=1), lambda d: d.update(observedExceptions=1),
            lambda d: d.update(spanCapacityPerStage=4097), lambda d: d.update(limits=''),
            lambda d: d.update(limits='x' * 8193), lambda d: d.update(perCallRows=[]),
            lambda d: d['abi'].update(verifiedComplete=False),
            lambda d: d['abi'].update(cloudDensityClassSha256='a' * 64),
            lambda d: d['abi'].update(cloudLayersClassSha256='b' * 64),
            lambda d: d['abi'].update(perCornerFaceVoxelHooks=1),
            lambda d: d['abi']['callSites'].update(publishToShapedMesh=True),
            lambda d: d['abi']['callSites'].update(shapedToUnitFaces=2),
            lambda d: d['abi']['callSites'].pop('shapedToColumnDepth'),
        )
        for index, mutate in enumerate(mutations):
            with self.subTest(mutation=index):
                value = report(); mutate(value['cloudPublicationStages'])
                with self.assertRaises(ValueError): validate(value)

    def test_supported_zero_counters_and_explicitly_unsupported_counters_are_valid(self):
        for cpu, allocation in ((False, False), (False, True), (True, False), (True, True)):
            with self.subTest(cpu=cpu, allocation=allocation):
                value = report(); d = value['cloudPublicationStages']
                d['counterSupport'] = {'threadCpuTime': cpu, 'allocatedBytes': allocation}
                for stage in d['stages'].values():
                    for kind in ('inclusive', 'exclusive'):
                        for metric, known in (('threadCpuTimeNs', cpu), ('allocatedBytes', allocation)):
                            stage[kind][metric] = {k: 0 for k in ('total', 'p50', 'p95', 'max')} if known else {}
                validate(value)

    def test_counter_support_cannot_hide_missing_or_fabricated_measurements(self):
        mutations = (
            lambda d: d['counterSupport'].pop('allocatedBytes'),
            lambda d: d['counterSupport'].update(threadCpuTime=1),
            lambda d: d['counterSupport'].update(allocatedBytes=False),
            lambda d: d['stages']['publish']['inclusive'].update(allocatedBytes={}),
            lambda d: d['stages']['publish']['inclusive'].pop('wallTimeNs'),
            lambda d: d['stages']['publish']['inclusive'].update(cpuTimeNs={}),
        )
        for index, mutate in enumerate(mutations):
            with self.subTest(mutation=index):
                value = report(); mutate(value['cloudPublicationStages'])
                with self.assertRaises(ValueError): validate(value)

    def test_call_counts_are_positive_bounded_and_follow_the_exact_outer_graph(self):
        for name, calls in (('publish', 0), ('publish', True), ('publish', 641), ('shapedMesh', 3),
                ('columnDepth', 3), ('unitFaces', 4097), ('closeDiagonalContacts', 3), ('unitFaces', 1)):
            with self.subTest(name=name, calls=calls):
                value = report(); value['cloudPublicationStages']['stages'][name]['calls'] = calls
                with self.assertRaises(ValueError): validate(value)
        for name in STAGES:
            value = report(); del value['cloudPublicationStages']['stages'][name]
            with self.assertRaises(ValueError): validate(value)

    def test_distributions_are_finite_integer_summaries_with_exact_nested_totals(self):
        for key, number in (('total', -1), ('total', True), ('total', float('nan')),
                ('total', 1 << 63), ('p50', float('inf')), ('p95', 2 ** 62), ('max', 0)):
            with self.subTest(key=key, number=number):
                value = report(); value['cloudPublicationStages']['stages']['publish']['inclusive']['wallTimeNs'][key] = number
                with self.assertRaises(ValueError): validate(value)
        for metric in METRICS:
            for stage, kind in (('publish', 'exclusive'), ('shapedMesh', 'exclusive'), ('unitFaces', 'exclusive')):
                with self.subTest(metric=metric, stage=stage, kind=kind):
                    value = report(); value['cloudPublicationStages']['stages'][stage][kind][metric]['total'] += 1
                    with self.assertRaises(ValueError): validate(value)
        value = report(); value['cloudPublicationStages']['stages']['publish']['inclusive']['wallTimeNs']['rows'] = []
        with self.assertRaises(ValueError): validate(value)


if __name__ == '__main__':
    unittest.main()
