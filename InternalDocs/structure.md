# Source Code Structure

This section provides a view of the Jython code base
mostly from the perspective of the kind of object you might be looking for.

All file paths here are relative to the project root.
We may use Java package names as the navigation
in place of file paths.
The implied file path is then relative to the relevant source root.
(There are several source roots: see the Gradle build.)

## Map

This is a Gradle project with (potentially) multiple sub-projects,
of which the `core` project is the first.

Here `(LEGACY)` means material preserved from Jython 2.
There is a lot of this at present, waiting to be moved and ported.
We take this approach because not everything in Jython 3 needs to be new,
and where the Jython 3 version of something evolves from legacy code,
we'd like to show that in history (if `git` will co-operate).

```
ast/            (LEGACY) Python scripts for ASDL to AST (in v2.5)
build-tools/    Tools supporting the build (special Gradle sub-project)
  python/
    lib/        Supporting libraries for the tools
    tool/       Programs, mostly generating code, some in the Gradle build

core/           Sub-project generating the `core` module
  config/       Configuration for the build (currently for logging and spelling)
  src/          Java source and related resources
    main/       core module source
    test/       most of the unit tests (JUnit)
    kernelTest  tests of kernel start-up (clean JVM each test)
    concurrenyTest
                tests of concurrency (minimal logging)

Doc/            (LEGACY) Currently outdated (useful?) HTML. For users.

grammar/        (LEGACY) ANTLR grammars
installer/
  src/          (LEGACY) source of the jython-installer JAR
  test/         (LEGACY) associated tests (not used?)
InternalDocs/   Overview for contributors (this). See also Javadoc.
Lib/            (LEGACY) Python Standard Library where not = CPython's
  test/         (LEGACY) The stdlib tests where not = CPython's
lib-python/     (LEGACY) Python Standard Library copied from CPython
maven/          (LEGACY) Ant build for the bundles we upload to Sonatype
Misc/           (LEGACY) Tools intended for maintainers. Mostly Python.
  codespell/    Configuration of spell-checker applied to PRs
  htgen/        (LEGACY) Tools supporting an old version of the website?
ProcessDocs/    Project processes for contributors (CLA, etc.)
src/            (LEGACY) Jython 2 objects (port to 3 or delete)
tests/          (LEGACY) Jython 2 tests (port to 3 or delete)
```


## Python Source Code Locations

### Python Standard Library

We expect to take the same approach as in Jython 2
of reusing the CPython code to the maximum extent,
including tests.

## Java Source Code Locations

This is a Gradle multi-project build,
but there is really only one sub-project `core` at present.
This sub-project combines both source for the module (product) and tests.
Tests are currently in the same packages as the code they test,
and may sometimes use package private access.

The build would be simpler if the tests could be a separate project
and use only public API.
Kernel tests probably require `--add-opens` to work.


### Built-in types

Built-in types,
meaning here those provided by Python and defined in Java,
are mostly found in `core/src/main/java/org/python/core`,
with supporting elements in other `org.python.*` packages.

Simple types have a structure broadly consistent with Jython 2,
where a class `PyFoo` represents a built-in type `foo`,
and there is a `public PyType PyFoo.TYPE` that is its type.
Note that `PyFoo` does not extend `PyObject`.
Exposed methods in `PyFoo` may be written as
instance methods (operating on `this`)
or static methods accepting a `PyFoo` argument.

An important feature of a few built-in types is that
they accept more than one implementation of their Python type.
For example,
the Python type `float` includes instances of `java.lang.Double`,
as easily as instances of `PyFloat`,
and methods define operations on `Double` as well as `PyFloat`.
We call this pattern "adoption".

For an adoptive built-in type, continuing the example of `float`,
the defining classes are located as follows:

* Principal implementation:
  [`org.python.core.PyFloat`](
  ../core/src/main/java/org/python/core/PyFloat.java).
* Further methods are in
  [a template for `PyFloatMethods.java`](
  ../core/src/main/javaTemplate/org/python/core/PyFloatMethods.java) 
  and a [Python code generator `PyFloat.py`](
  ../build-tools/python/lib/core/PyFloat.py)
  used during the build to create:
  [`org.python.core.PyFloatMethods`](
  ../core/build/generated/javaTemplate/java/main/org/python/core/PyFloatMethods.java).
* There are relevant tests in:
  [`core/src/test/java/org/python/core`](
  ../core/src/test/java/org/python/core) 
  but the main regression test will come from the Python Standard Library,
  possibly with Jython-specific additions.

For historical reasons and to maintain similarity with CPython,
the naming is not always so consistent as `float->PyFloat`,
for example `int->PyLong`, `str->PyUnicode`.

The implementations of `object` and `type` are special.
They are largely hidden away in `org.python.kernel`.

[`org.python.core.PyObject`](
../core/src/main/java/org/python/core/PyObject.java)
holds static methods and `PyObject.TYPE`,
while the methods are in
[`org.python.kernel.PyObjectMethods`](
../core/src/main/java/org/python/core/PyFloat.java).
It has no instances.

[`org.python.core.PyType`](
../core/src/main/java/org/python/core/PyType.java)
is no more than an interface,
naming lookup and informational instance methods.
It has several a static (and final) methods in it,
of which `PyType.TYPE()` is one.
(There is no `static final PyType.TYPE` member
for reasons to do with initialisation.)


### Built-in functions

`__builtins__` (and `sys` when we have it)
need privileged access to core classes and so are in
[`org.python.core`](
../core/src/main/java/org/python/core).
The `__builtins__` module is defined in
[`org.python.core.BuiltinModule`](
../core/src/main/java/org/python/core/BuiltinModule.java)



### Built-in modules

A Python module defined in Java is typically defined in
[`org.python.modules`](../core/src/main/java/org/python/modules),
if it is essential to the core interpreter.

We only have essential modules for now,
but later it may make sense to have a distinct product
(meaning a distinct Gradle sub-project and JAR)
to contain modulesa stripped-down interpreter could run without.
