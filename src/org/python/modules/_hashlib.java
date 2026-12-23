/* Copyright (c) Jython Developers */
package org.python.modules;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.Map;

import org.python.core.ArgParser;
import org.python.core.BufferProtocol;
import org.python.core.ClassDictInit;
import org.python.core.Py;
import org.python.core.PyArray;
import org.python.core.PyBUF;
import org.python.core.PyBuffer;
import org.python.core.PyFloat;
import org.python.core.PyFrozenSet;
import org.python.core.PyObject;
import org.python.core.PyString;
import org.python.core.PyTuple;
import org.python.core.PyType;
import org.python.core.PyUnicode;
import org.python.core.Untraversable;
import org.python.core.util.StringUtil;
import org.python.expose.ExposedGet;
import org.python.expose.ExposedMethod;
import org.python.expose.ExposedType;

/**
 * The Python _hashlib module: provides hashing algorithms via
 * java.security.MessageDigest.
 *
 * The 'openssl' method prefix is to match CPython and provide what the pure python
 * hashlib.py module expects.
 */
public class _hashlib implements ClassDictInit {

    /** A mapping of Python algorithm names to MessageDigest names. */
    private static final Map<String, String> algorithmMap = new HashMap<String, String>() {{
            put("sha1", "sha-1");
            put("sha224", "sha-224");
            put("sha256", "sha-256");
            put("sha384", "sha-384");
            put("sha512", "sha-512");
    }};

    public static final PyFrozenSet openssl_md_meth_names =
            new PyFrozenSet(new PyTuple(Py.newString("md5"), Py.newString("sha1"),
            Py.newString("sha224"), Py.newString("sha256"), Py.newString("sha384"),
            Py.newString("sha512")));

    public static void classDictInit(PyObject dict) {
        dict.__setitem__("__name__", Py.newString("_hashlib"));
        dict.__setitem__("algorithmMap", null);
        dict.__setitem__("classDictInit", null);
    }

    public static PyObject new$(String name) {
        return new$(name, null);
    }

    public static PyObject new$(String name, PyObject obj) {
        name = name.toLowerCase();
        // NOTE: we're not disallowing other MessageDigest algorithms
        if (algorithmMap.containsKey(name)) {
            name = algorithmMap.get(name);
        }

        Hash hash = new Hash(name);
        if (obj != null) {
            hash.update(obj);
        }
        return hash;
    }

    /**
     * The bytes of a str, of a unicode (in the default encoding), or of any object offering a
     * simple byte view such as bytearray, memoryview, buffer or array.array (as CPython's
     * {@code s*} argument format).
     *
     * @param obj to convert
     * @param what start of the {@code TypeError} message when {@code obj} is unsuitable
     * @return the bytes
     */
    private static byte[] asBytes(PyObject obj, String what) {
        if (obj instanceof PyUnicode) {
            return StringUtil.toBytes(((PyUnicode) obj).encode());
        } else if (obj instanceof PyString) {
            return StringUtil.toBytes(obj.toString());
        } else if (obj instanceof PyArray) {
            return StringUtil.toBytes(((PyArray) obj).tostring());
        } else if (obj instanceof BufferProtocol) {
            try (PyBuffer view = ((BufferProtocol) obj).getBuffer(PyBUF.SIMPLE)) {
                byte[] bytes = new byte[view.getLen()];
                view.copyTo(bytes, 0);
                return bytes;
            } catch (ClassCastException e) {
                throw Py.TypeError(e.getMessage());
            }
        }
        throw Py.TypeError(what + ", not " + obj.getType().fastGetName());
    }

    public static PyString __doc__pbkdf2_hmac = new PyString(
            "pbkdf2_hmac(hash_name, password, salt, iterations, dklen=None) -> key\n\n"
            + "Password based key derivation function 2 (PKCS #5 v2.0) with HMAC as\n"
            + "pseudorandom function.");

    /**
     * PBKDF2 with HMAC (RFC 8018), as {@code _hashlib.pbkdf2_hmac} in CPython 2.7.8 and later,
     * which {@code hashlib} publishes. HMAC is computed here from {@link MessageDigest} rather
     * than {@code javax.crypto.Mac}, because the latter refuses an empty password, which CPython
     * accepts.
     */
    public static PyString pbkdf2_hmac(PyObject[] args, String[] kws) {
        ArgParser ap = new ArgParser("pbkdf2_hmac", args, kws,
                new String[] {"hash_name", "password", "salt", "iterations", "dklen"}, 4);
        String name = ap.getString(0);
        if (name == null) {
            // getString() converts None to null
            throw Py.TypeError("pbkdf2_hmac() argument 1 must be string, not None");
        }
        name = name.toLowerCase();
        byte[] password = asBytes(ap.getPyObject(1),
                "pbkdf2_hmac() argument 2 must be string or buffer");
        byte[] salt = asBytes(ap.getPyObject(2), "pbkdf2_hmac() argument 3 must be string or buffer");
        PyObject iterationsObj = ap.getPyObject(3);
        if (iterationsObj instanceof PyFloat) {
            // asLong() would truncate it. (CPython does truncate a float dklen.)
            throw Py.TypeError("integer argument expected, got float");
        }
        long iterations = iterationsObj.asLong();
        PyObject dklenObj = ap.getPyObject(4, Py.None);

        if (algorithmMap.containsKey(name)) {
            name = algorithmMap.get(name);
        }
        Integer blockSize = Hash.blockSizes.get(name);
        if (blockSize == null) {
            // The HMAC block size is only known for these algorithms.
            throw Py.ValueError("unsupported hash type");
        }
        MessageDigest md = Hash.getDigest(name);

        if (iterations < 1) {
            throw Py.ValueError("iteration value must be greater than 0.");
        } else if (iterations > Integer.MAX_VALUE) {
            throw Py.OverflowError("iteration value is too great.");
        }
        int hLen = md.getDigestLength();
        long dklen = dklenObj == Py.None ? hLen : dklenObj.asLong();
        if (dklen < 1) {
            throw Py.ValueError("key length must be greater than 0.");
        } else if (dklen > Integer.MAX_VALUE) {
            throw Py.OverflowError("key length is too great.");
        }

        // HMAC key preparation (RFC 2104): hash a long key, then pad to the block size.
        byte[] key = password.length > blockSize ? md.digest(password) : password;
        byte[] ipad = new byte[blockSize], opad = new byte[blockSize];
        for (int i = 0; i < blockSize; i++) {
            byte k = i < key.length ? key[i] : 0;
            ipad[i] = (byte) (k ^ 0x36);
            opad[i] = (byte) (k ^ 0x5c);
        }
        MessageDigest inner = Hash.getDigest(name), outer = Hash.getDigest(name);
        inner.update(ipad);
        outer.update(opad);

        byte[] dk = new byte[(int) dklen];
        byte[] block = new byte[salt.length + 4];
        System.arraycopy(salt, 0, block, 0, salt.length);
        for (int b = 1, pos = 0; pos < dk.length; b++) {
            block[salt.length] = (byte) (b >>> 24);
            block[salt.length + 1] = (byte) (b >>> 16);
            block[salt.length + 2] = (byte) (b >>> 8);
            block[salt.length + 3] = (byte) b;
            byte[] u = hmac(inner, outer, block);
            byte[] t = u.clone();
            for (long j = 1; j < iterations; j++) {
                u = hmac(inner, outer, u);
                for (int i = 0; i < t.length; i++) {
                    t[i] ^= u[i];
                }
            }
            int n = Math.min(hLen, dk.length - pos);
            System.arraycopy(t, 0, dk, pos, n);
            pos += n;
        }
        return Py.newString(StringUtil.fromBytes(dk));
    }

    /** HMAC of {@code msg}, given digests already primed with the padded key. */
    private static byte[] hmac(MessageDigest inner, MessageDigest outer, byte[] msg) {
        try {
            MessageDigest i = (MessageDigest) inner.clone();
            MessageDigest o = (MessageDigest) outer.clone();
            i.update(msg);
            o.update(i.digest());
            return o.digest();
        } catch (CloneNotSupportedException e) {
            throw Py.RuntimeError("_hashlib: digest cannot be cloned for HMAC");
        }
    }

    public static PyObject openssl_md5() {
        return openssl_md5(null);
    }

    public static PyObject openssl_md5(PyObject obj) {
        return new$("md5", obj);
    }

    public static PyObject openssl_sha1() {
        return openssl_sha1(null);
    }

    public static PyObject openssl_sha1(PyObject obj) {
        return new$("sha1", obj);
    }

    public static PyObject openssl_sha224() {
        return openssl_sha224(null);
    }

    public static PyObject openssl_sha224(PyObject obj) {
        return new$("sha224", obj);
    }

    public static PyObject openssl_sha256() {
        return openssl_sha256(null);
    }

    public static PyObject openssl_sha256(PyObject obj) {
        return new$("sha256", obj);
    }

    public static PyObject openssl_sha384() {
        return openssl_sha384(null);
    }

    public static PyObject openssl_sha384(PyObject obj) {
        return new$("sha384", obj);
    }

    public static PyObject openssl_sha512() {
        return openssl_sha512(null);
    }

    public static PyObject openssl_sha512(PyObject obj) {
        return new$("sha512", obj);
    }

    /**
     * A generic wrapper around a MessageDigest.
     */
    @Untraversable
    @ExposedType(name = "_hashlib.HASH")
    public static class Hash extends PyObject {

        public static final PyType TYPE = PyType.fromClass(Hash.class);

        /** The hash algorithm name. */
        @ExposedGet
        public String name;

        /** The hashing engine. */
        private MessageDigest digest;

        /** Supposed block sizes of algorithms for the block_size attribute. */
        static final Map<String, Integer> blockSizes = new HashMap<String, Integer>() {{
                put("md5", 64);
                put("sha-1", 64);
                put("sha-224", 64);
                put("sha-256", 64);
                put("sha-384", 128);
                put("sha-512", 128);
            }};

        public Hash(String name) {
            this(name, getDigest(name));
        }

        private Hash(String name, MessageDigest digest) {
            super(TYPE);
            this.name = name;
            this.digest = digest;
        }

        static MessageDigest getDigest(String name) {
            try {
                return MessageDigest.getInstance(name);
            } catch (NoSuchAlgorithmException nsae) {
                throw Py.ValueError("unsupported hash type");
            }
        }

        /**
         * Clone the underlying MessageDigest.
         *
         * @return a copy of MessageDigest
         */
        private MessageDigest cloneDigest() {
            try {
                synchronized (this) {
                    return (MessageDigest)digest.clone();
                }
            } catch (CloneNotSupportedException cnse) {
                throw Py.RuntimeError(String.format("_hashlib.HASH (%s) internal error", name));
            }
        }

        /**
         * Safely calculate the digest without resetting state.
         *
         * @return a byte[] calculated digest
         */
        private byte[] calculateDigest() {
            return cloneDigest().digest();
        }

        public void update(PyObject obj) {
            HASH_update(obj);
        }

        @ExposedMethod
        final void HASH_update(PyObject obj) {
            byte[] input = asBytes(obj, "update() argument 1 must be string or read-only buffer");
            synchronized (this) {
                digest.update(input);
            }
        }

        public PyObject digest() {
            return HASH_digest();
        }

        @ExposedMethod
        final PyObject HASH_digest() {
            return Py.newString(StringUtil.fromBytes(calculateDigest()));
        }

        public PyObject hexdigest() {
            return HASH_hexdigest();
        }

        @ExposedMethod
        final PyObject HASH_hexdigest() {
            byte[] result = calculateDigest();
            // Make hex version of the digest
            char[] hexDigest = new char[result.length * 2];
            for (int i = 0, j = 0; i < result.length; i++) {
                int c = ((result[i] >> 4) & 0xf);
                c = c > 9 ? c + 'a' - 10 : c + '0';
                hexDigest[j++] = (char)c;
                c = result[i] & 0xf;
                c = c > 9 ? c + 'a' - 10 : c + '0';
                hexDigest[j++] = (char)c;
            }
            return Py.newString(new String(hexDigest));
        }

        public PyObject copy() {
            return HASH_copy();
        }

        @ExposedMethod
        final PyObject HASH_copy() {
            return new Hash(name, cloneDigest());
        }

        @ExposedGet(name = "digestsize")
        public synchronized int getDigestSize() {
            return digest.getDigestLength();
        }

        @ExposedGet(name = "digest_size")
        public int getDigest_size() {
            return getDigestSize();
        }

        @ExposedGet(name = "block_size")
        public PyObject getBlockSize() {
            Integer size = blockSizes.get(name);
            if (size == null) {
                return Py.None;
            }
            return Py.newInteger(size);
        }

        @Override
        public String toString() {
            return String.format("<%s HASH object @ %s>", name, Py.idstr(this));
        }
    }
}
