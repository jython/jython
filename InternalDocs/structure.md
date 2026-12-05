# Source Code Structure

This section provides a view of the Jython code base
mostly from the perspective of the kind of object you might be looking for.

All file paths here are relative to the project root.
We may use Java package names as the navigation
in place of file paths.
The implied file path is then relative to `src` or `test

## Map

Documentation is patchy in many parts of the source.
The vast majority of the Jython code base is familiar and understood,
but in some parts of the tree,
the only people intimate with the content are no longer active in the project.

There are several topic-focused collections of material, code-generation tools and tests,
that we do not routinely use but might benefit from if we understood them,
and could update them.
At present, with a few exceptions,
if scripts and tests are not mentioned in `build.xml`,
they may be junk or overlooked gems.

```
ast/            Python scripts related to ASDL to AST generation (in v2.5)
bugtests/       old tests (optional)
Doc/            Currently outdated (useful?) HTML. Intended for users.
extlibs/        Dependency JARs (installed with Jython)
grammar/        ANTLR grammars
installer/
  src/          source of the jython-installer JAR
  test/         associated tests (not used?)
InternalDocs/   The code and how it works for contributors (this)
Lib/            Python Standard Library where not identical to CPython's
  test/         The stdlib tests where not identical to CPython's
lib-python/     Python Standard Library copied from CPython
maven/          Ant build for the bundles we upload to Sonatype
Misc/           Tools intended for maintainers. Mostly Python.
  codespell/    Configuration of spell-checker applied to PRs
  htgen/        Tools supporting an old version of the website?
ProcessDocs/    Project processes for contributors (CLA, etc.)
src/
  com/
    xhaus/
      modjy/    The modjy plug-in
    ziclix/
  META-INF/     Content for the META-INF folder of our JARs
  org/
    python/     Primary Java codebase: consult Javadoc
  shell/        The Jython launchers for 
  templates/    Generator for subclasses of built-in core types
tests/
    c/
    java/
      com/
        ziclix/ zxJDBC tests
      javatests/
                Core tests in Java written in the unnamed package (old)
      org/
          python/
                Core tests in Java written in org.python (later)
    modjy/      modjy server plug-in tests
    policy/     ?
    python/     Tests in Python. Mostly mysterious.
      custom_proxymaker/
      testpkg/
    shell/      Tests in shell scripts. (Actually, just one.)
```


## Python Source Code Locations

### Python Standard Library

We re-use as much as possible of the Python Standard Library (the "stdlib"),
but in many cases we need a modified version of a library module for Jython.

Modules we re-use without modification are in `lib-python/2.7`.
These have been copied from CPython **and are never modified intentionally**.
They haven't all been copied from the same (patch) version of CPython.
And it appears some *have* been modified since they were retrieved,
but that makes it difficult to update them from CPython.

The modified ones are in `Lib`, as in the CPython project.
During the build,
the standard library is copied from `lib-python/2.7`  to `dist/Lib`,
and from `Lib` to `dist/Lib`,
so identically-named files in `Lib` (the Jython-specific ones)
take precedence in the merged library.

There are also a good few modules, especially amongst the unit tests,
that only exist for Jython:
they have `java` in the name, or another marker.
Module names like `test_X_jy` may be supplementary to `test_X`,
or supersede it

### The (Windows) Launcher

Jython, of course, is fundamentally a Java program (JAR),
but typing the launch command starting with `java`
and the options that make it usable is tiresome.
There is a shell script to compose the command on Unix-like systems,
and a Python 2.7 script at `src/shell/jython.py`,
from which we generate `python.exe` (manually) each time the Python changes.


## Java Source Code Locations

This is a single (i.e. monolithic) Java project
and so the bulk of the source is in package structure below `src/`,
or for unit tests in Java, below `tests/java`, 
in the root of the project.
Jython pre-dates the introduction of module structure to Java (project Jigsaw).

Note that Java source files may contain multiple classes.
(Some of this code also pre-dates nested classes.)


### Built-in types

Built-in types,
meaning here those provided by Python and defined in Java,
are found in `src/org/python/core`.
For a built-in type, for example `float`,
the naming of classes and tests is:

* Principal implementation:
  [`src/org/python/core/PyFloat.java`](../src/org/python/core/PyFloat.java).
* [`src/templates/float.derived`](../src/templates/float.derived) specifies
  `src/org/python/core/PyFloatDerived.java`
  (see ([Generated Derived Classes](generated_derived_classes.md))).
* Tests:
  [`python-lib/2.7/test/test_float.py`](../lib-python/2.7/test/test_float.py)
  and [`Lib/test/test_float_jy.py`](../Lib/test/test_float_jy.py).

However, for historical reasons and to maintain similarity with CPython,
the naming is not always so consistent as `float->PyFloat`,
for example `int -> PyInteger`.


### Built-in functions

Built-in functions are implemented in a single source file (but many classes):
* Implementation: 
  [`src/org/python/core/__builtins__.java`](../src/org/python/core/__builtins__.java).
* Tests:
  [`lib-python/2.7/test/test_builtin.py`](../lib-python/2.7/test/test_builtin.py)
  and [`Lib/test/test_builtin_jy.py`](../Lib/test/test_builtin_jy.py).


### Built-in modules

A Python module defined in Java is typically defined in
[`org.python.modules`](../src/org/python/modules).
For example, for the `math` module:

* Implementation:
  [`/src/org/python/modules/math.java`](../src/org/python/modules/math.java)
* Tests: [`Lib/test/test_math.py`](../Lib/test/test_math.py)
  superseding the `lib-python` tests, 
  and [`Lib/test/test_math_jy.py`](../Lib/test/test_math_jy.py).

A Python module defined in Python is typically defined in `Lib`
or `lib-python/2.7` when we are able to use the Python implementation directly.
There may be a supporting module implemented in Java in `org.python.modules`
that will be referenced from the Python with an underscore.
(The author of the Python module thinks it is in C, but never mind.)

For example, for `codecs` module:

* Implementation:
  [`lib-python/2.7/codecs.py`](../lib-python/2.7/codecs.py).
* Supporting implementation in Java:
  [`org.python.modules._codecs`](../src/org/python/modules/_codecs.java)
* Tests: [`Lib/test/test_codecs.py`](../Lib/test/test_codecs.py)
  superseding the `lib-python` tests, 
  and [`Lib/test/test_codecs_jy.py`](../Lib/test/test_codecs_jy.py).

Many useful modules are implemented in pure Python and
come from the `lib-python` tree.
Where they need compiled support or tweaks to accommodate Jython,
there is quite a lot of variety in the implementation.
The pattern shown for (`codecs`) is normative but in the minority.
A mapping of built-in module names to implementations is found in
[`org.python.modules.Setup`](../src/org/python/modules/Setup.java).

For the documentation of modules, we rely almost entirely on
the widely-available module documentation published from
the CPython project.
Specifics of the Jython implementation of a module are
not (at the time of writing) comparably documented, 
but a sensible choice would be to mirror CPython and use:

* `Doc/library/<module>`

