"""Misc operator module tests

Made for Jython.
"""
import collections
import operator
import sys
import unittest
from test import test_support

class OperatorTestCase(unittest.TestCase):

    class NewStyle(object):
        pass
    class OldStyle:
        pass
    class HasGetitem(object):
        def __getitem__(self, name):
            return 'foo'
    class HasInt(object):
        def __int__(self):
            return 1
    class HasLong(object):
        def __long__(self):
            return 1
    class HasFloat(object):
        def __float__(self):
            return 1.0

    # obj, isNumberType, isMappingType, isSequenceType
    tests = (
        (type, False, False, False),
        (type.__dict__, False, True, False), # dictproxy
        (globals(), False, True, False), # stringmap
        ({}, False, True, False),
        ('', False, False, True),
        (u'', False, False, True),
        ([], False, False, True),
        ((), False, False, True),
        (xrange(5), False, False, True),
        (set(), False, False, False),
        (frozenset(), False, False, False),
        (1, True, False, False),
        (2L, True, False, False),
        (3.0, True, False, False),
        (4j, True, False, False),
        (None, False, False, False),
        (Ellipsis, False, False, False),
        (Exception(), False, False, True),
        (collections.deque(), False, False, True),
        (collections.defaultdict(), False, True, False),
        (collections.namedtuple('test', 't'), False, False, False),
        (NewStyle(), False, False, False),
        (OldStyle(), not sys.platform.startswith('java'), False, False),
        (HasGetitem(), False, True, True),
        (HasInt(), True, False, False),
        (HasFloat(), True, False, False),
        )

    def test_isNumberType(self):
        for obj, isNumberType, _, _ in self.tests:
            self.assert_istype(operator.isNumberType, obj, isNumberType)

    def test_isMappingType(self):
        for obj, _, isMappingType, _ in self.tests:
            self.assert_istype(operator.isMappingType, obj, isMappingType)

    def test_isSequenceType(self):
        for obj, _, _, isSequenceType in self.tests:
            self.assert_istype(operator.isSequenceType, obj, isSequenceType)

    def assert_istype(self, func, obj, result):
        self.assertEqual(func(obj), result, '%s %s should be: %s' %
                         (type(obj), func.__name__, result))


class CompareDigestTestCase(unittest.TestCase):
    # Cases beyond CPython's test_hmac.CompareDigestTestCase

    def test_unicode_beyond_ascii(self):
        cd = operator._compare_digest
        self.assertTrue(cd(u'h\xe9\U0001f600', u'h\xe9\U0001f600'))
        self.assertFalse(cd(u'h\xe9\U0001f600', u'h\xe9\U0001f601'))
        self.assertFalse(cd(u'h\xe9', u'h\xe9!'))

    def test_wide_array_items(self):
        # Compared byte for byte, whatever the item size (CPython 2 rejects arrays)
        from array import array
        cd = operator._compare_digest
        self.assertTrue(cd(array('i', [1, 2]), array('i', [1, 2])))
        self.assertFalse(cd(array('i', [1, 2]), array('i', [1, 3])))
        self.assertTrue(cd(array('i', [1]), array('i', [1]).tostring()))
        self.assertFalse(cd(array('h', [1, 2]), array('i', [1, 2])))

    def test_modified_array(self):
        # The current content is compared, not that at some earlier export
        from array import array
        cd = operator._compare_digest
        for typecode in 'bBhHiIlLfd':
            a, b = array(typecode, [1, 2]), array(typecode, [1, 2])
            self.assertTrue(cd(a, b))
            a[0] = 9
            self.assertFalse(cd(a, b))
            b[0] = 9
            self.assertTrue(cd(a, b))

    def test_concurrent(self):
        # Threads sharing an operand share its buffer, and must not upset the export count
        import threading
        cd = operator._compare_digest
        token, shared = 'x' * 16, bytearray('x' * 16)
        errors = []
        def compare():
            try:
                for _ in xrange(20000):
                    if not (cd(token, 'x' * 16) and cd(shared, 'x' * 16)):
                        raise AssertionError("unequal")
            except BaseException as e:
                errors.append(e)
        threads = [threading.Thread(target=compare) for _ in range(8)]
        for t in threads:
            t.start()
        for t in threads:
            t.join()
        self.assertEqual(errors, [])
        # No export is outstanding, so this may be resized
        shared.append('y')

    def test_different_lengths(self):
        cd = operator._compare_digest
        self.assertFalse(cd('', 'a'))
        self.assertFalse(cd('a', ''))
        self.assertTrue(cd('', ''))


def test_main():
    test_support.run_unittest(OperatorTestCase, CompareDigestTestCase)


if __name__ == "__main__":
    test_main()
