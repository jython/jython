# FormatTest_examples.py Generate examples for FormatTest.java
#
# This program generates test material for the FormatTest program
# in Jython 3, in handy tear-off sections, for manual editing into
# the tests. It does not generate the test program as a whole.

import string, math

# Values and formats for testing int.__format__
ival = [42, -42, 226, 128013, 2**31-1, -2**31,
        False, True, 2**36, -2**36, 7**42]

ifmt = ["d", "o", "x", "X", "b",
       ",d", "#o", "#X", "+d", " d",
       "5", "^6", "~<5", "0=+6" ]

# Values and formats for testing float.__format__
fval = [42., -42., -22.75, 128.005, 0.3**42, -0.3**42,
        7.1**42, -7.1**42, float(math.factorial(22)),
        math.inf, -math.inf, math.nan]

ffmt = ["f", "8.3f", "12f", "0.2f", "+6.1F",
        "_f", "12_.4f", "012.4f", "012,.4f",
        "<15.1f", "^15.1f", ">15.1F",
        "~<15.1f", "~^15.1F", "~>15.1f",
        "", "g", "8.3g", "12g", "0.2g", "+6.1G",
        "_", "_g", "12_.4g", "012.4g", "012,.4g",
        "<15.1g", "^15.1g", ">15.1G",
        "~<15.1g", "~^15.1G", "~>15.1g",
        "e", "8.3e", "12e", "0.2e", "+6.1E", "12_.4e", "012.4e",
        "_e", "12_.4e", "012.4e", "012,.4e",
        "<15.1e", "^15.1e", ">15.1E",
        "~<15.1e", "~^15.1E", "~>15.1e"]

# Values and formats for testing float.__format__
sval = ["", "Test", "café", "λόγος",
        "画蛇添足", "A 🐍 and a 🦓"]

sfmt = ["", "s", "5s", "<5s", "^5s", ">5s", "4.3s",
        "20s", "<20s", "^20s", ">20s", "20.3s",
        "20", "<20", "^20", ">20"]



def java_literal(v):
    '''Print single value as Java literal'''
    if isinstance(v, bool):
        return repr(v).lower()
    elif isinstance(v, int):
        if 2**31 > v >= -2**31:
            return repr(v)
        else:
            return f'new BigInteger("{v!r:s}")'
    elif isinstance(v, str):
        return '"' + v + '"'
    else: # float
        if math.isnan(v):
            return 'Double.NaN'
        elif math.isinf(v):
            if v > 0:
                return 'Double.POSITIVE_INFINITY'
            else:
                return 'Double.NEGATIVE_INFINITY'
        return repr(v)

def table():
    for f in ifmt:
        print("{:8s} : {!r:20}".format(f, format(123, f)))

def gen_example(func_name, values, fmt):
    args = '", "'.join(format(v, fmt) for v in values)
    return f'{func_name}("{fmt:s}", "{args}"), //'



# Table of literals for int.__format__ test
print('- -'*20)
print('static final Object[] VALUES = {',
      ', '.join(java_literal(v) for v in ival), '};')
print()

# Stream of examples for int.__format__ test
for f in ifmt:
    print(gen_example('intExample', ival, f))
print(");")
print()


# Table of literals for float.__format__ test
print('- -'*20)
print('static final Object[] VALUES = {',
      ', '.join(java_literal(v) for v in fval), '};')
print()

# Explore the transition between fixed-point and exponential
for v in ((10**i) / 7 for i in range(-6, 18)):
    print(v)
    for f in ('', 'g', '.8g'):
        s = format(v, f)
        print(f"  {f!r:6s} -> {s!r}")

# Stream of examples for float.__format__ test
for f in ffmt:
    print(gen_example('floatExample', fval, f))
print(");")


# Table of literals for str.__format__ test
print('- -'*20)
print('static final Object[] VALUES = {',
      ', '.join(java_literal(v) for v in sval), '};')
print()

# Stream of examples for str.__format__ test
for f in sfmt:
    print(gen_example('strExample', sval, f))
print(");")
print()


