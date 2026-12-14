# The Type System

The type system is the central component of the run-time system
provided by the `core` module (JAR).
Jython is highly protective of its `type` objects,
and the mechanisms used to create them.


## Two Layers Control Visibility

Java clients and extension modules
must have an equivalent capability to the CPython C API
applicable to types.
Yet within the run-time core,
spanning the several implementation packages,
we need access to we do not want to become appear in the API for clients.

We solve this problem using Java modules (of course),
essentially in two layers, the `core` and `kernel` packages.
Public in `core` means client API,
whilst public in `kernel` means visible within the module.

The `kernel` package is not exported:
things declared `public` in it are accessible across the `core` module,
without becoming client API.
It contains the classes that define `type` and `object`,
the various concrete classes of `type`,
a registry able to map Java classes to Python types,
and a factory for creating new Python types.

The `core` package contains the classes that define
the common built-in types (except for `type` and `object`).
It contains the interface `PyType`
and a `PyObject` class containing `static` members relevant to `object`.

These are not the only packages in the core module,
but structurally every package is providing either
client API like `core` or internal API like `kernel`.
Features of the client API are also referenced by our implementation,
of course.


## Public Face

Python type objects are everywhere.
Outside the runtime implementation they have the Java type
[`org.python.core.PyType`](
../core/src/main/java/org/python/core/PyType.java)
which an interface.
There is no concrete `PyType` implementation class
as far as client code is concerned.

This interface offers API equivalent to CPython's:
name lookup and informational instance methods.

`PyType` has several a static methods:

* the static type factory `PyType.fromSpec()`,
* the type enquiry function `PyType.of()`, and
* the constant function `PyType.TYPE()` returning the object `type`.

(There is no `static final PyType.TYPE` member
for technical reasons to do with initialisation.)


## Type System Initialisation

The type system is a singleton that is assembled on demand,
once client code touches any part of the Jython implementation
that needs Jython type services.
(This is any point on the API that involves a Python object.)

The client does not have to cause initialisation explicitly.
Type system creation runs in the first thread in the JVM
that (directly or indirectly) calls a type service.
It is known as the "bootstrap thread".
During that time,
all other threads that call a type service will be blocked,
and when type system creation is complete,
those requests will complete normally.

No special status is given to the bootstrap thread
once it has done the work.


## Private Implementation

The behaviour of all actual `type` objects is in
[`org.python.kernel.BaseType`](
../core/src/main/java/org/python/kernel/BaseType.java),
its superclasses and subclasses.

Type objects are created in the type factory
[`org.python.kernel.TypeFactory`](
../core/src/main/java/org/python/kernel/TypeFactory.java),
responding to a specification (a `TypeSpec`)
passed to `PyType.fromSpec()`.
Once created they appear in a type registry,
so that they may be found again.
The factory creates a particular subclass of
`org.python.kernel.BaseType` according to the needs of the specification.

The type factory is single-threaded,
to avoid creating duplicate type objects.
A thread that enters it to construct a type "owns the factory"
until the work is complete,
but the registry is fronted by a non-blocking cache,
so that existing types can be found even when the factory is occupied.
Only a cache miss, by a thread other than the owning thread,
results in blocking.

Only the kernel can make an acceptable `type` object.
Clients cannot create one just by implementing `PyType`.
Where the client API accepts a `PyType` argument,
it will be cast to a `BaseType` before too long.


### The `TYPE` Members of Python Objects

By convention, every class that defines a Python type
contains a `public static final PyType TYPE` field
that is initialised with the type object.
(`type` breaks the convention, as noted.)
Initialisation of the defining class involves
creation of a specification (a `TypeSpec`) to pass to `PyType.fromSpec()`.

We stick to this convention because the idiom `PyFloat.TYPE`
(for example), for referring to `float`,
is convenient and close to the CPython C API idiom `PyFloat_TYPE`.

Generally, `static` data is a concurrency hazard,
because the potential exists for a thread to read that field,
before the initialisation of the class assigns a value to it.
This arises where one type refers to another during its creation.
These causes have been noted in tests:

* The `TypeSpec` constructed as an argument to `PyType.fromSpec()`
  refers to some other type object
  causing defining class of *that other* type to begin initialisation.
* Exposed members of the defining class need descriptors,
  Descriptors are Python objects,
  so their classes defining type members themselves.
* The wrappers on exposed members of the defining class
  involve type checks and conversions from another defining class,
  or values of them like `None`,
  leading to initialisation of those classes in turn.

Our first defence is that the JVM
does not expose a partially initialised class
to any thread other than the one initialising it.
The second threade is blocked until the class is properly initialised.
So the problem is confined to a thread visiting its own
unfinished classes (and reading `TYPE` as `null`).

Secondly, the type factory is able to cope with recursive calls,
from the thread that currently owns it.
It holds a batch of type objects under construction,
each nested call adding a new specification to the batch.
A type object will be created immediately for the specification,
deferring completion of its Python properties until later.
Enquiries can return the correct type object,
but where the dictionary is not yet filled
with the descriptors that result from exposure of members.
(We say it is "Java ready" but not "Python ready".)
All the types in the batch are made Python ready,
and registered for other threads to find,
before the factory becomes free.

Finally, the class
[`org.python.core.TypeSystem`](
../core/src/main/java/org/python/core/TypeSystem.java)
arranges the creation of critical built-in types:
`object`, `type`, the descriptor classes,
the adoptive types and a few others,
so that when the bootstrap thread leaves the type system,
it is in working order.
Tests in the Gradle target `core:kernelTests` trigger this process,
each in its own way on a fresh JVM,
and look for correct state.


### Potential Races During Lookup on Types

`PyType.lookup()` may be in a race with attribute assignment,
where multiple threads contend for the `__dict__` of a type.
Every update to the dictionary of a type entails
complex adjustments that run up and down the `__mro__` of the type.

It is clear then,
that a sophisticated system of checks and locks is required
to obtain correct behaviour without creating deadlocks.
We've got some idea how to do this, but not implemented it.

The puzzle is that tests intended to fail when that race occurs,
do never fail, even when we try quite hard.
(This work is in the "Very Slow Jython" prototype.)
This means we have no effective test
with which to validate a proposed scheme of locks.


