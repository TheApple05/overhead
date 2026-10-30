"""Pure logical-prefix evidence/ABI guards. No Java process, graphics, worlds or user instance."""
import copy
import struct
from pathlib import Path
import tempfile
import unittest
import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from early_logical_prefix import (CLASS_FILES, COUNTERS, FAMILY, FAMILY_CLASSES, POLICY, PROPERTY,
    SOURCE_FILES, class_inventory, validate_logical_prefix_report, verify_logical_prefix_harness)


def observed(faces=0, arrays=0, slots=0):
    return {'available': True, 'faces': faces, 'cornerVectors': faces * 4, 'cacheArrays': arrays, 'cacheReferenceSlots': slots}


def fixture(compact=True, mode='allocation'):
    abi = {'available': True, 'listType': 'dev.overhead.render.AmbientFaceList', 'columnType': 'dev.overhead.render.PlanktonColumn',
           'completeScalarCursorAndCounters': True, 'initialization': 'before-reset-warmup-and-measurement'} if compact else {
           'available': False, 'reason': 'selected-production-has-no-compact-list-class'}
    counter = observed() if compact else {'available': False}
    receipt = {'policy': POLICY, 'completePrefixSemantics': True, 'checks': 640, 'comparedFaces': 6400,
               'rawComparisons': 0 if compact else 6400, 'sharedImmutableColumnComparisons': 6400 if compact else 0,
               'scalarComparisons': 0, 'failedChecks': 0, 'additionalWorldQueries': 0, 'compactAbi': abi,
               'compatibilityCounters': {name: counter.copy() for name in ('beforeReset', 'afterWarmup', 'routeEnd', 'warmupDelta', 'routeDelta')},
               'scope': 'Explicit QA work remains in process/JFR; full production stages retain publication.'}
    phase = {'clientTicks': 640, 'logicalPrefixObservation': receipt}
    return {'logicalPrefixObservationPolicy': POLICY, **({'allocationRoute': phase} if mode == 'allocation' else {'timingPasses': [copy.deepcopy(phase) for _ in range(4)]})}


def class_bytes(name, methods=(), constants=()):
    """Small structural class fixture; deliberately never executable or used in native launch."""
    pool = []
    def utf8(value):
        raw=value.encode('utf-8').replace(b'\0', b'\xc0\x80');pool.append(b'\x01'+struct.pack('>H',len(raw))+raw);return len(pool)
    own=utf8(name);pool.append(b'\x07'+struct.pack('>H',own));own_class=len(pool)
    descriptors=[(utf8(method),utf8(descriptor)) for method,descriptor in methods]
    for value in constants:utf8(value)
    data=b'\xca\xfe\xba\xbe'+struct.pack('>HHH',0,69,len(pool)+1)+b''.join(pool)
    data+=struct.pack('>HHHH',0x21,own_class,0,0)+struct.pack('>HH',0,len(descriptors))
    for method,descriptor in descriptors:data+=struct.pack('>HHHH',0,method,descriptor,0)
    return data+struct.pack('>H',0)


def harness(root):
    reference=Path(root)/'reference';classes=reference/'build/classes/java/gametest';source=reference/'src/gametest/java'
    for name in SOURCE_FILES:
        path=source/name;path.parent.mkdir(parents=True,exist_ok=True)
        content=POLICY+' '+PROPERTY if name==FAMILY+'.java' else '"'+FAMILY+'"'
        path.write_text(content,'utf-8')
    for name in CLASS_FILES:
        methods=[];constants=[]
        if name==FAMILY+'.class':methods=[('prepare','()L'+FAMILY+'$Session;'),('discover','(Ljava/lang/ClassLoader;)L'+FAMILY+'$Access;')]
        if name==FAMILY+'$Session.class':methods=[('beforeReset','()V'),('afterWarmup','()V'),('finish','()V'),('report','()Ljava/util/Map;'),('prefixEquals','(Ljava/util/List;Ljava/util/List;)Z')]
        if name.endswith('LivingOceanVisualFixture$Driver.class'):methods=[('enableLogicalPrefixObservation','()V')];constants=[FAMILY+'$Session']
        if name.endswith('EarlyOceanEvidenceIdentity.class'):constants=[FAMILY]
        path=classes/name;path.parent.mkdir(parents=True,exist_ok=True);path.write_bytes(class_bytes(name[:-6],methods,constants))
    return reference,[str(classes)]


class LogicalPrefixEvidenceTests(unittest.TestCase):
    def test_explicit_legacy_unavailable_and_observed_zero_both_validate(self):
        for compact in (False,True):
            for mode in ('allocation','timing'):validate_logical_prefix_report(fixture(compact,mode),requested=True,mode=mode)

    def test_expansion_anywhere_is_retained_and_delta_must_match(self):
        value=fixture();c=value['allocationRoute']['logicalPrefixObservation']['compatibilityCounters']
        c.update(afterWarmup=observed(5,1,5),routeEnd=observed(15,3,15),warmupDelta=observed(5,1,5),routeDelta=observed(10,2,10))
        validate_logical_prefix_report(value,requested=True,mode='allocation')
        c['routeDelta']=observed()
        with self.assertRaises(ValueError):validate_logical_prefix_report(value,requested=True,mode='allocation')

    def test_default_old_evidence_stays_unchanged_and_requested_old_evidence_fails(self):
        for mode in ('allocation','timing','footage','pixels','detail-probe'):
            validate_logical_prefix_report({},requested=False,mode=mode)
        with self.assertRaises(ValueError):validate_logical_prefix_report({},requested=True,mode='allocation')
        with self.assertRaises(ValueError):validate_logical_prefix_report(fixture(),requested=False,mode='allocation')

    def test_strict_negatives(self):
        mutations=[lambda r:r.pop('logicalPrefixObservationPolicy'),lambda r:r['allocationRoute'].update(clientTicks=639),
            lambda r:r['allocationRoute']['logicalPrefixObservation'].update(checks=639),
            lambda r:r['allocationRoute']['logicalPrefixObservation'].update(checks=True),
            lambda r:r['allocationRoute']['logicalPrefixObservation'].update(failedChecks=1),
            lambda r:r['allocationRoute']['logicalPrefixObservation'].update(additionalWorldQueries=1),
            lambda r:r['allocationRoute']['logicalPrefixObservation'].update(comparedFaces=6401),
            lambda r:r['allocationRoute']['logicalPrefixObservation']['compactAbi'].update(completeScalarCursorAndCounters=False),
            lambda r:r['allocationRoute']['logicalPrefixObservation']['compatibilityCounters'].pop('beforeReset'),
            lambda r:r['allocationRoute']['logicalPrefixObservation']['compatibilityCounters']['routeEnd'].update(faces=1),
            lambda r:r['allocationRoute']['logicalPrefixObservation']['compatibilityCounters']['routeDelta'].update(faces=-1)]
        for mutate in mutations:
            value=fixture();mutate(value)
            with self.assertRaises(ValueError):validate_logical_prefix_report(value,requested=True,mode='allocation')
        value=fixture(False);value['allocationRoute']['logicalPrefixObservation']['compatibilityCounters']['routeEnd']['faces']=0
        with self.assertRaises(ValueError):validate_logical_prefix_report(value,requested=True,mode='allocation')
        with self.assertRaises(ValueError):validate_logical_prefix_report(fixture(),requested=True,mode='detail-probe')

    def test_class_inventory_handles_modified_utf8_and_rejects_truncation(self):
        data=class_bytes('fixture/Identity',[('method','()V')],['prefix\0suffix'])
        name,methods,constants=class_inventory(data)
        self.assertEqual(name,'fixture/Identity');self.assertIn(('method','()V'),methods);self.assertIn('prefix\0suffix',constants)
        for bad in (b'',data[:-1],data+b'extra'):
            with self.assertRaises(ValueError):class_inventory(bad)

    def test_preflight_requires_complete_new_source_runtime_abi_and_identity(self):
        with tempfile.TemporaryDirectory() as root:
            reference,entries=harness(root);receipt=verify_logical_prefix_harness(reference,entries)
            self.assertEqual(set(receipt['classFiles']),CLASS_FILES);self.assertEqual(set(receipt['sourceFiles']),SOURCE_FILES)
            cpu=reference/'build/classes/java/gametest/dev/overhead/qa/BenchmarkLogicalFacesRegression.class'
            cpu.write_bytes(class_bytes('dev/overhead/qa/BenchmarkLogicalFacesRegression'))
            self.assertEqual(verify_logical_prefix_harness(reference,entries),receipt)
            path=reference/'build/classes/java/gametest'/(FAMILY+'$Reader.class');path.unlink()
            with self.assertRaises(ValueError):verify_logical_prefix_harness(reference,entries)
        with tempfile.TemporaryDirectory() as root:
            reference,entries=harness(root)
            path=reference/'build/classes/java/gametest'/(FAMILY+'$Unexpected.class');path.write_bytes(class_bytes(FAMILY+'$Unexpected'))
            with self.assertRaises(ValueError):verify_logical_prefix_harness(reference,entries)
        with tempfile.TemporaryDirectory() as root:
            reference,entries=harness(root)
            path=reference/'build/classes/java/gametest'/(FAMILY+'$Session.class');path.write_bytes(class_bytes(FAMILY+'$Session'))
            with self.assertRaises(ValueError):verify_logical_prefix_harness(reference,entries)
        with tempfile.TemporaryDirectory() as root:
            reference,entries=harness(root)
            (reference/'src/gametest/java/dev/overhead/qa/EarlyOceanEvidenceIdentity.java').write_text('missing helper','utf-8')
            with self.assertRaises(ValueError):verify_logical_prefix_harness(reference,entries)


if __name__=='__main__':unittest.main()
