# frame_stack.py
#
# The current frame, as seen by locals(), is the caller's again after a
# call returns.


def g():
    b = 2
    return b

def f():
    a = 7
    # Nested calls, one after another
    r = g() + g()
    return locals()


# After a nested call, locals() is that of the calling function
f_locals = f()

# After a call, locals() is that of the module
m = 42
g()
module_m = locals()['m']


# Delete since function object not marshallable:
del f, g
