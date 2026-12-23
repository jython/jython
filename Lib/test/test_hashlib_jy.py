# encoding: utf-8
"""Misc hashlib tests

Made for Jython.
"""
import hashlib
import unittest
from array import array
from test import test_support

class HashlibTestCase(unittest.TestCase):

    def test_unicode(self):
        self.assertEqual(hashlib.md5(u'foo').hexdigest(),
                         'acbd18db4cc2f85cedef654fccc4a4d8')
        self.assertRaises(UnicodeEncodeError, hashlib.md5, u'Gráin amháiñ')

    def test_array(self):
        self.assertEqual(hashlib.sha1(array('c', 'hovercraft')).hexdigest(),
                         '496df4d8de2c71973d7e917c4fbe57e6ad46d738')
        intarray = array('i', range(5))
        self.assertEqual(hashlib.sha1(intarray).hexdigest(),
                         hashlib.sha1(intarray.tostring()).hexdigest())

    def test_buffer_types(self):
        # As CPython, update() accepts any object offering a simple byte view
        expected = hashlib.md5('ab').hexdigest()
        for data in (bytearray('ab'), memoryview('ab'), buffer('ab')):
            self.assertEqual(hashlib.md5(data).hexdigest(), expected)
            h = hashlib.sha256()
            h.update(data)
            self.assertEqual(h.hexdigest(), hashlib.sha256('ab').hexdigest())
        self.assertRaises(TypeError, hashlib.md5, 1)

    def test_buffer_of_modified_array(self):
        # The hash is of the current content, not that at some earlier export
        a = array('i', [1, 2])
        b = buffer(a)
        self.assertEqual(hashlib.md5(b).digest(), hashlib.md5(a.tostring()).digest())
        a[0] = 9
        self.assertEqual(hashlib.md5(b).digest(), hashlib.md5(a.tostring()).digest())


class Pbkdf2TestCase(unittest.TestCase):
    # Expected values were computed by OpenSSL (PKCS5_PBKDF2_HMAC), on which CPython
    # builds _hashlib.pbkdf2_hmac.

    def check(self, expected, *args, **kwargs):
        self.assertEqual(hashlib.pbkdf2_hmac(*args, **kwargs).encode('hex'), expected)

    def test_from_hashlib(self):
        # hashlib takes the Java implementation, not its pure-Python fallback
        self.assertEqual(hashlib.pbkdf2_hmac.__module__, '_hashlib')

    def test_edge_cases(self):
        # Empty password and salt (which javax.crypto.Mac would refuse)
        self.check('1e437a1c79d75be61e91141dae20affc4892cc99', 'sha1', '', '', 1)
        # Password longer than the block size, case-insensitive name, long dklen
        self.check('67d018b60adb45b90545db70abcdeaed95688a338fa570efc898d592337f1064'
                   'b4e2e8db98d01b92b32524759e45eb9156918b467a3cb07c55dc08c628ea4f48'
                   'd0f17dbb53324a4202c0616b6ac2cfd2082656603f432cf54d6b9715a8655359'
                   'b405e41c', 'SHA512', 'x' * 200, 's', 2, 100)
        # Truncated key, keyword arguments
        self.check('ea4b66d403', hash_name='sha1', password='p', salt='s',
                   iterations=2, dklen=5)
        self.check('c417d2d11bdb6e', 'md5', bytearray('pw'), buffer('salt'), 10, 7)
        self.check('57544d7d975bc7579b52f5d84989dc998b2914ceb1a93b7eab1de8ab',
                   'sha224', 'p', 's', 2, None)

    def test_unicode(self):
        # Encoded in the default encoding, as by CPython's "s*" argument format
        self.check('b095208e7496b1a485a5dbe9532b318591fa266c', 'sha1', u'pw', 'salt', 3)
        self.assertRaises(UnicodeEncodeError, hashlib.pbkdf2_hmac, 'sha1', u'\xe9', 's', 1)

    def test_errors(self):
        f = hashlib.pbkdf2_hmac
        self.assertRaises(ValueError, f, 'sha1', 'p', 's', 0)
        self.assertRaises(ValueError, f, 'sha1', 'p', 's', 1, 0)
        self.assertRaises(ValueError, f, 'nope', 'p', 's', 1)
        self.assertRaises(OverflowError, f, 'sha1', 'p', 's', 2**31)
        self.assertRaises(TypeError, f, None, 'p', 's', 1)
        self.assertRaises(TypeError, f, 1, 'p', 's', 1)
        self.assertRaises(TypeError, f, 'sha1', 1, 's', 1)
        # A float iteration count is an error, not truncated
        self.assertRaises(TypeError, f, 'sha1', 'p', 's', 1.9)
        self.assertRaises(TypeError, f, 'sha1', 'p', 's', iterations=2.0)
        self.assertRaises(TypeError, f, 'sha1', 'p', 's')


def test_main():
    test_support.run_unittest(HashlibTestCase, Pbkdf2TestCase)


if __name__ == '__main__':
    test_main()
