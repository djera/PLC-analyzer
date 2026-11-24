import unittest
from collect_local_writes import Collector


def block(steps, boolean=False):
    symbols = {'x': {'name': '#x', 'scope': 'Local', 'type': 'Bool' if boolean else 'Int'},
               'flag': {'name': 'Enable', 'scope': 'Global'}}
    networks = []
    for position, instructions in enumerate(steps, 1):
        elements = {'$power': {'id': '$power', 'kind': 'POWER_RAIL', 'gate': 'Powerrail'}}
        for eid, instruction, refs, parent in instructions:
            for ref in refs.values():
                if ref not in symbols:
                    symbols[ref] = {'name': ref, 'scope': 'Constant'}
            if instruction == 'CONTACT':
                directions, power, kind = {}, ['in'], 'CONTACT'
            elif instruction == 'COIL':
                directions, power, kind = {}, ['in'], 'COIL'
            else:
                directions, power, kind = {'EN': 'INPUT', 'ENO': 'OUTPUT'}, ['EN'], 'FUNCTION'
                for pin in refs:
                    directions[pin] = 'OUTPUT' if pin.upper().startswith('OUT') else 'INPUT'
                if instruction == 'INC': directions['IN/OUT'] = 'IN_OUT'
            elements[eid] = {'id': eid, 'kind': kind, 'gate': 'Contact' if instruction == 'CONTACT' else 'Coil' if instruction == 'COIL' else instruction,
                'instruction': instruction if kind == 'FUNCTION' else None, 'operandRefs': refs,
                'pinDirections': directions, 'powerInputs': power, 'powerOutputs': ['out'] if kind in ('CONTACT', 'COIL') else ['ENO'],
                'incoming': [{'fromElementId': parent, 'fromPin': 'out' if parent == '$power' or parent == 'contact' else 'ENO',
                              'toPin': power[0]}], 'negatedPins': []}
        networks.append({'position': position, 'refId': str(position), 'title': 'Test',
                         'elements': elements, 'executionOrder': list(elements), 'issues': []})
    return {'symbols': symbols, 'networks': networks}


class LocalWriteTests(unittest.TestCase):
    def test_multiple_assignments_increments_and_value_at_program_point(self):
        program = block([
            [('first', 'MOVE', {'IN': '0', 'OUT1': 'x'}, '$power')],
            [('second', 'MOVE', {'IN': '2', 'OUT1': 'x'}, '$power')],
            [('third', 'MOVE', {'IN': '3', 'OUT1': 'x'}, '$power'),
             ('increment', 'INC', {'operand': 'x'}, 'third')],
            [('add', 'ADD', {'IN1': 'x', 'IN2': '1', 'OUT': 'x'}, '$power')]])
        collector = Collector(program); collector.collect()
        self.assertEqual(len(collector.locals['#x']['writes']), 5)
        self.assertEqual(collector.value_at('#x', 2)['resolved']['value'], 0)
        self.assertEqual(collector.value_at('#x', 3)['resolved']['value'], 2)
        self.assertEqual(collector.value_at('#x', 3, 'increment')['resolved']['value'], 3)
        self.assertEqual(collector.value_at('#x', 4)['resolved']['value'], 4)
        self.assertEqual(collector.value_at('#x')['resolved']['value'], 5)
        self.assertEqual(collector.locals['#x']['reads'][-1]['resolvedValue']['value'], 4)

    def test_conditional_write_preserves_previous_value_and_later_increment(self):
        program = block([[('contact', 'CONTACT', {'operand': 'flag'}, '$power'),
                          ('move', 'MOVE', {'IN': '2', 'OUT1': 'x'}, 'contact')],
                         [('inc', 'INC', {'operand': 'x'}, '$power')]])
        unknown = Collector(program); unknown.collect()
        self.assertFalse(unknown.value_at('#x')['resolved']['known'])
        for enabled, expected in ((False, 1), (True, 3)):
            collector = Collector(program, {'Enable': enabled}); collector.collect()
            self.assertEqual(collector.value_at('#x')['resolved']['value'], expected)

    def test_ordinary_coil_is_written_false_when_rung_false(self):
        program = block([[('contact', 'CONTACT', {'operand': 'flag'}, '$power'),
                          ('coil', 'COIL', {'operand': 'x'}, 'contact')]], boolean=True)
        collector = Collector(program, {'Enable': False}); collector.collect()
        self.assertIs(collector.locals['#x']['assumedInitialValue'], False)
        self.assertIs(collector.value_at('#x')['resolved']['value'], False)
        self.assertFalse(collector.locals['#x']['writes'][0]['conditional'])

    def test_or_uses_numbered_input_pins(self):
        program = block([[('contact', 'CONTACT', {'operand': 'flag'}, '$power'),
                          ('join', 'OR', {}, '$power'), ('coil', 'COIL', {'operand': 'x'}, 'contact')]], boolean=True)
        elements = program['networks'][0]['elements']
        elements['join'].update(kind='OR', instruction=None, powerInputs=['in'], powerOutputs=['out'],
            incoming=[{'fromElementId': '$power', 'fromPin': 'out', 'toPin': 'in1'},
                      {'fromElementId': 'contact', 'fromPin': 'out', 'toPin': 'in2'}])
        elements['coil']['incoming'] = [{'fromElementId': 'join', 'fromPin': 'out', 'toPin': 'in'}]
        collector = Collector(program, {'Enable': False}); collector.collect()
        self.assertIs(collector.value_at('#x')['resolved']['value'], True)

    def test_indexed_signal_uses_local_value_at_read(self):
        program = block([[('set', 'MOVE', {'IN': '2', 'OUT1': 'x'}, '$power')]])
        program['symbols']['array'] = {'name': 'Array[#x]', 'scope': 'Global'}
        collector = Collector(program, {'Array[2]': 42}); collector.collect()
        self.assertEqual(collector.evaluate(collector.read_symbol('array')), 42)


if __name__ == '__main__':
    unittest.main()
