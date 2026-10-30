"""Strict functional program observations for one immutable Photon/P25 candidate."""
from __future__ import annotations

from shader_compatibility_evidence import CHECKPOINTS, exact_keys, require

PRODUCTION_SHA = 'a02fd8fb55be32382ac99dbc30b3150e2fa66bd8a6d489466350d1ee5a658c66'
POLICY = 'photon-p25-observed-program-selected-returns-v2'
PROGRAMS = ('ENTITIES_TRANSLUCENT', 'EMISSIVE_ENTITIES', 'PARTICLES_TRANSLUCENT')
ROLES = ('LEGACY', 'LIT_BODY', 'ORGANISM_CORE', 'SOFT_HALO')
COUNT_KEYS = ('legacyCallbacks', 'selectedCallbacks', 'staleCallbacks', 'shadowCallbacks',
    'legacyNativeCalls', 'legacyNativeVertices', 'legacyLodCalls', 'legacyLodVertices',
    'legacyEntityCalls', 'legacyEntityVertices', 'legacyParticleCalls', 'legacyParticleVertices',
    'selectedNativeCalls', 'selectedNativeVertices', 'selectedLodCalls', 'selectedLodVertices',
    'selectedEntityCalls', 'selectedEntityVertices', 'selectedParticleCalls', 'selectedParticleVertices',
    'shadowVertices', 'staleVertices')
ROLE_KEYS = tuple(program + ':' + role for program in PROGRAMS for role in ROLES)
EXPECTED_POLICY = {'owner': 'AUTO', 'shadersActive': True, 'retainShaderRoles': True,
                   'softHalos': False, 'emissiveCores': True, 'fallbackReason': ''}
OPTIONAL_STATE = {'photon14': True, 'emissionReady': True, 'emissionLimitation': ''}
POOL_SAVE_POLICY = 'disposable-pool-save-access-denied-real-client-ticks-v1'


def validate_pool_transition_save(value):
    exact_keys(value, {'policy', 'maxRetries', 'minimumClientTickGap', 'attempts', 'retryCount', 'status',
        'tickCounterDetached', 'savedSettingsVerifiedInMemory', 'savedSettingsVerifiedOnDisk', 'failureClass'}, 'disposable pool save')
    require(value['policy'] == POOL_SAVE_POLICY and type(value['maxRetries']) is int and value['maxRetries'] == 3
            and type(value['minimumClientTickGap']) is int and value['minimumClientTickGap'] == 2
            and value['status'] == 'saved_and_verified' and value['tickCounterDetached'] is True
            and value['savedSettingsVerifiedInMemory'] is True and value['savedSettingsVerifiedOnDisk'] is True
            and value['failureClass'] == '', 'pool transition was not saved and verified with detached tick observation')
    attempts = value['attempts']
    require(isinstance(attempts, list) and 1 <= len(attempts) <= 4
            and type(value['retryCount']) is int and value['retryCount'] == len(attempts) - 1, 'pool save attempt bound/count differs')
    previous = None
    for index, row in enumerate(attempts):
        exact_keys(row, {'index', 'clientTick', 'exceptionClass', 'succeeded', 'memoryMatches', 'diskMatches', 'verificationPerformed'}, 'pool save attempt')
        require(type(row['index']) is int and row['index'] == index and type(row['clientTick']) is int
                and 0 <= row['clientTick'] <= 4096 and (previous is None or row['clientTick'] - previous >= 2)
                and all(type(row[key]) is bool for key in ('succeeded', 'memoryMatches', 'diskMatches', 'verificationPerformed')),
                'pool save retry did not observe two distinct real client ticks')
        previous = row['clientTick']; final = index == len(attempts) - 1
        require(row['exceptionClass'] == ('' if final else 'java.nio.file.AccessDeniedException')
                and row['succeeded'] is final and row['memoryMatches'] is final and row['diskMatches'] is final
                and row['verificationPerformed'] is final, 'pool save retried another error or accepted an unverified state')


def counts(value, keys):
    exact_keys(value, keys, 'Photon bounded counters')
    require(all(type(item) is int and 0 <= item <= 1_000_000_000_000 for item in value.values()),
            'Photon counters must be bounded primitive integers')
    require(all(value[key] % 3 == 0 for key in keys if key.endswith('Vertices') or ':' in key),
            'Photon counts must describe complete triangles')


def bindings(rows, *, startup=False, expected_policy=None):
    expected_policy = EXPECTED_POLICY if expected_policy is None else expected_policy
    require(isinstance(rows, list) and 0 < len(rows) <= (16 if startup else 128), 'observed program bindings missing')
    seen = set()
    for row in rows:
        exact_keys(row, {'pipeline', 'program', 'assignmentGeneration'} | (set() if startup else {'afterTerrain', 'framePolicy', 'optionalState'}), 'actual program binding')
        require(isinstance(row['pipeline'], str) and row['pipeline'].startswith('overhead:pipeline/iris/')
                and row['program'] in PROGRAMS and type(row['assignmentGeneration']) is int
                and 1 <= row['assignmentGeneration'] <= 4096
                and (startup or type(row['afterTerrain']) is bool), 'unknown actual pipeline/program observation')
        require(startup or row['framePolicy'] == expected_policy and row['optionalState'] == OPTIONAL_STATE,
                'actual submitted PreparedFrame policy/readiness differs')
        identity = repr(sorted(row.items()))
        require(identity not in seen, 'duplicate program binding'); seen.add(identity)


def validate_photon_presentation(main, *, body_minimum=False, body_maximum=False, natural_arrival=False):
    """Call after the unchanged full natural/live-clock/clean-close shader validator."""
    require(all(type(value) is bool for value in (body_minimum,body_maximum,natural_arrival))
            and sum((body_minimum,body_maximum,natural_arrival))<=1,
            'explicit Photon candidate selectors must be exclusive booleans')
    expected_policy, expected_sha, expected_ledger_policy = EXPECTED_POLICY, PRODUCTION_SHA, POLICY
    if body_minimum:
        from photon_body_minimum_evidence import EXPECTED_POLICY as p26_policy, PRODUCTION_SHA as p26_sha, PRESENTATION_POLICY
        expected_policy, expected_sha, expected_ledger_policy = p26_policy, p26_sha, PRESENTATION_POLICY
    if body_maximum:
        from photon_body_maximum_evidence import EXPECTED_POLICY as p29_policy, PRODUCTION_SHA as p29_sha, PRESENTATION_POLICY
        expected_policy, expected_sha, expected_ledger_policy = p29_policy, p29_sha, PRESENTATION_POLICY
    if natural_arrival:
        from natural_arrival_evidence import EXPECTED_POLICY as p32_policy, PRODUCTION_SHA as p32_sha, PRESENTATION_POLICY
        expected_policy, expected_sha, expected_ledger_policy = p32_policy, p32_sha, PRESENTATION_POLICY
    ledger = main.get('photonPresentation')
    validate_pool_transition_save(main.get('poolTransitionConfigSave'))
    exact_keys(ledger, {'schemaVersion', 'policy', 'status', 'checkpoints', 'worldClosedNormally',
        'gpuCompletionClaimed', 'performanceAcceptance', 'startupAssignmentCount', 'startupBindings',
        'productionJarSha256', 'fieldAbi', 'completedAssignments', 'assignmentFailures', 'assignmentFailureObservationValid'}, 'Photon ledger')
    require(type(ledger['schemaVersion']) is int and ledger['schemaVersion'] == 1 and ledger['policy'] == expected_ledger_policy
            and ledger['status'] == 'runtime_observed_requires_natural_visual_review'
            and ledger['worldClosedNormally'] is True and ledger['gpuCompletionClaimed'] is False
            and ledger['performanceAcceptance'] is False and ledger['productionJarSha256'] == expected_sha
            and type(ledger['startupAssignmentCount']) is int and 10 <= ledger['startupAssignmentCount'] <= 4096,
            'Photon identity/lifecycle/scope is invalid')
    require(ledger['assignmentFailureObservationValid'] is True, 'assignment failure observation was incomplete')
    failures = ledger['assignmentFailures']
    require(isinstance(failures, list) and len(failures) <= 64, 'assignment failure records exceed the bound')
    import re
    class_name = re.compile(r'[A-Za-z_$][A-Za-z0-9_$]*(?:\.[A-Za-z_$][A-Za-z0-9_$]*)+')
    for failure in failures:
        exact_keys(failure, {'pipeline', 'program', 'exceptionClass', 'causeClasses', 'attempts'}, 'failed assignment')
        require(isinstance(failure['pipeline'], str) and failure['pipeline'].startswith('overhead:pipeline/iris/')
                and failure['program'] in PROGRAMS and type(failure['attempts']) is int and 1 <= failure['attempts'] <= 1_000_000
                and isinstance(failure['exceptionClass'], str) and class_name.fullmatch(failure['exceptionClass']) is not None
                and isinstance(failure['causeClasses'], list) and len(failure['causeClasses']) <= 4
                and all(isinstance(value, str) and class_name.fullmatch(value) is not None for value in failure['causeClasses']),
                'failed assignment diagnostics must contain only bounded class names, never messages/stacks/paths')
    exact_keys(ledger['fieldAbi'], {'renderSetupField', 'pipelineField'}, 'cached actual field ABI')
    require(all(isinstance(value, str) and value.startswith('net.minecraft.client.renderer.rendertype.')
                for value in ledger['fieldAbi'].values()), 'actual RenderType field ABI is missing')
    bindings(ledger['startupBindings'], startup=True)
    require(len(ledger['startupBindings']) == 10
            and sum(row['program'] == 'EMISSIVE_ENTITIES' for row in ledger['startupBindings']) == 2,
            'both actual optional depth-convention assignments are required')
    assignments = ledger['completedAssignments']
    require(isinstance(assignments, list) and 10 <= len(assignments) <= 4096, 'bounded completed assignment history missing')
    for sequence, assignment in enumerate(assignments, 1):
        bindings([assignment], startup=True)
        require(assignment['assignmentGeneration'] == sequence, 'completed assignment generation sequence differs')
    observed = {(row['pipeline'], row['program'], row['assignmentGeneration']) for row in assignments}
    require(all((row['pipeline'], row['program'], row['assignmentGeneration']) in observed
                for row in ledger['startupBindings']), 'startup bindings were not observed completed assignments')
    points = ledger['checkpoints']; require(isinstance(points, list) and len(points) == 6, 'all Photon boundaries required')
    for index, (point, name) in enumerate(zip(points, CHECKPOINTS)):
        exact_keys(point, {'name', 'policy', 'optionalState', 'counters', 'phaseDelta', 'programRoleVertices',
                         'programRoleDelta', 'actualBindings', 'balanced'}, 'Photon checkpoint')
        require(point['name'] == name and point['policy'] == expected_policy and point['optionalState'] == OPTIONAL_STATE
                and all(type(point['policy'][key]) is bool for key in ('shadersActive', 'retainShaderRoles', 'softHalos', 'emissiveCores'))
                and type(point['optionalState']['photon14']) is bool and type(point['optionalState']['emissionReady']) is bool
                and point['balanced'] is True, 'Photon policy/readiness/order is invalid')
        for key in ('counters', 'phaseDelta'): counts(point[key], COUNT_KEYS)
        for key in ('programRoleVertices', 'programRoleDelta'): counts(point[key], ROLE_KEYS)
        if index:
            for field, keys in (('counters', COUNT_KEYS), ('programRoleVertices', ROLE_KEYS)):
                require(all(point[field][key] >= points[index - 1][field][key] for key in keys), 'Photon counter reset/decrease')
        if index % 2 == 0:
            require(not any(point['phaseDelta'].values()) and not any(point['programRoleDelta'].values()), 'nonzero Photon start delta')
            # No submission needs to precede the very first start boundary.
            if point['actualBindings']: bindings(point['actualBindings'], expected_policy=expected_policy)
            continue
        bindings(point['actualBindings'], expected_policy=expected_policy)
        require(all((row['pipeline'], row['program'], row['assignmentGeneration']) in observed for row in point['actualBindings']),
                'actual callback context has no completed assignment witness')
        delta, roles = point['phaseDelta'], point['programRoleDelta']; start = points[index - 1]
        require(all(delta[key] == point['counters'][key] - start['counters'][key] for key in COUNT_KEYS)
                and all(roles[key] == point['programRoleVertices'][key] - start['programRoleVertices'][key] for key in ROLE_KEYS),
                'Photon phase delta disagrees with actual counters')
        require(delta['selectedCallbacks'] > 0 and delta['selectedEntityVertices'] > 0
                and roles['ENTITIES_TRANSLUCENT:LIT_BODY'] > 0 and roles['EMISSIVE_ENTITIES:ORGANISM_CORE'] > 0,
                'missing positive actual body/core program coverage')
        require(all(delta[key] == 0 for key in ('legacyNativeCalls', 'legacyNativeVertices', 'legacyLodCalls', 'legacyLodVertices',
            'selectedNativeCalls', 'selectedNativeVertices', 'selectedLodCalls', 'selectedLodVertices', 'shadowVertices', 'staleVertices')),
            'shader observations used a native/LOD/stale/shadow route')
        require(all(roles[program + ':SOFT_HALO'] == 0 for program in PROGRAMS)
                and roles['ENTITIES_TRANSLUCENT:ORGANISM_CORE'] == 0
                and roles['EMISSIVE_ENTITIES:LIT_BODY'] == 0 and roles['EMISSIVE_ENTITIES:LEGACY'] == 0
                and sum(roles['PARTICLES_TRANSLUCENT:' + role] for role in ROLES) == 0,
                'actual program-role partition differs from Photon presentation')
        require(sum(roles.values()) == sum(delta[key] for key in COUNT_KEYS if key.endswith('Vertices') and key not in ('staleVertices', 'shadowVertices')),
                'program-role vertices disagree with actual old/selected return totals')
        require(delta['selectedCallbacks'] + delta['legacyCallbacks'] - delta['staleCallbacks']
                == sum(delta[key] for key in COUNT_KEYS if key.endswith('Calls')),
                'production callback and successful emitter returns do not balance')
        programs = {row['program'] for row in point['actualBindings']}
        require({'ENTITIES_TRANSLUCENT', 'EMISSIVE_ENTITIES'} <= programs, 'actual submitted program contexts absent')
    return {'status': 'runtime_observed_requires_natural_visual_review', 'actualProgramContextsObserved': True,
            'compatibilityAcceptance': False, 'performanceAcceptance': False, 'gpuCompletionClaimed': False}
