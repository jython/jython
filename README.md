[![APIdia](https://apidia.net/java/Jython/3/badge.svg)](https://apidia.net/java/Jython/3)

# Jython 3: Python 3 for the Java Platform

This is the development repository of Jython,
the implementation of Python in Java.

You are looking at the branch intended to support version 3.x of Python:
it doesn't build anything useful right now.
Jython 3.x is not yet a viable product you can use in applications.
Head over to [the 2.7 branch](https://github.com/jython/jython/tree/master)
to find the current release.


## Target

Along with good language and runtime compatibility with CPython 3.11,
Jython 3.11 is intended to provide substantial support of the Python ecosystem,
and solid Java integration.

For more about the target see the
[Jython 3 MVP](https://www.jython.org/jython-3-mvp)
page.

See [ACKNOWLEDGMENTS](ACKNOWLEDGMENTS) for details about Jython's copyright,
license, contributors, and mailing lists.
Consult [NEWS](NEWS) for detailed release notes, including bugs fixed,
backwards breaking changes, and new features.
We are sincerely grateful to all who contribute to Jython, by bug reports, patches,
pull requests, documentation changes and e-mail discussions.


## Current focus of work

The current focus is to establish a foundation for the run-time
that makes good use of the dynamic language features of the JVM.
There is a growing set of classes here to test the architectural ideas
underpinning the new foundation.

The code of the Jython 2 implementation is also present on this branch,
waiting to be shifted onto the new foundations (or definitively dropped),
file by file. It does not participate in the build.


## How to build Jython

### Build using `Gradle` for development

Jython may be built using `Gradle`.
```
$ ./gradlew build
```
In its present state, no executable is built, although there is a JAR,
that in principle could be used in sample programs.

Jython is normally built only to run the unit tests (the `core:test` target):
```
$ ./gradlew core:test
```
The documentation built by the `core:javadoc` target may also be interesting.
Running the unit tests in `core/src/test/java`,
under a debugger in an IDE,
is perhaps the best way to explore how the code works.

### A Simple REPL

You can explore the current implementation at a Python prompt.
This works by compiling to CPython bytecode using your system Python,
not by compilation to JVM code,
but execution takes place entirely within the Jython interpreter,
using objects that it creates.
(Be warned that a lot is still missing.)
```
$ ./gradlew --console=plain repl
...
Jython 3 (prototype) using CPython compiler python
Ctrl-D to exit.
>>> 6*7
42
>>> def fac(n):
...     f = n
...     while n > 1:
...         f = f * (n:=n-1)
...     return f
...
>>> fac(3)
6
>>> fac(100)
93326215443944152681699238856266700490715968264381621468592963895217599993229915608941463976156518286253697920827223758251185210916864000000000000000000000000
```
On Windows you may need ctrl-C to exit.


## Other Useful Documentation

* [Internal Documentation](InternalDocs) Overview and structure of code.
  For more detail read the Javadoc.

Watch this space for further developments.

