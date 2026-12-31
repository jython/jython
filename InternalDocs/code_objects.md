# Code Objects

A `CodeObject` is a built-in Python type
that represents compiled executable code,
such as a compiled module, function or class.

Python-the-language requires certain attributes in a `code` object,
such as `co_name`, `co_varnames`, `co_code`, etc.,
defined in the data model,
which we provide also in Jython.
Many of these reflect metadata necessary to support its use from Python,
and we have API to support this,
although internally the implementation may differ from
this surface appearance shaped by earlier implementation.


## The Pattern `code-function-frame`

The `code` object acts as a factory for `function` objects,
and the `function` object for `frame` objects.
In fact `function` delegates that to `code`,
so ` code` is the factory of both.

We are used to seeing function definitions (`def`) in Python source,
but the object stored in compiled code (`.pyc` files) is a serialised `code` object.
Think of the `code` object as a structured constant:
it is immutable, and must one of the items in the `co_consts` of
the code object executing when we encounter the `def`, as
the `def` statement is an executable statement that references this constant.
However, the running code brings its own environment to the definition:
its globals and a closure (its cell variables),
as well as the default values of positional and keyword arguments,
specified in the signature and computed at this point.

That is the action at run time.
The `code`, however, contains all of the static information from compile time,
derived from the function definition, including:
* file and name information,
* the names of local variables,
  * which are free or bound cell variables,
  * which of them are positional or keyword parameters, and
  * which if any are positional or keyword collectors (`*args`, `**kwargs`).
* boolean characteristics (`CodeFlags`) such as generator nature or nesting. 

The layout constrains the allowable signatures in the `def` statement,
but something is wrong with the compiler or run time support
if ever they do not match.
We find it useful to define a `Layout` object (interface)
to hold that information for the `code` object (`PyCode`).

When the `def` statement executes,
the result is a `function` object (`PyFunction`).
The function refers back to the code object that created it, and
holds the extra information (e.g. globals) from the definition.

When a code object is to be executed with `exec()` or `eval()`,
those functions implicitly create a no-argument `PyFunction` to call,
so the pattern is consistent.

```mermaid
classDiagram
    direction LR

    PyCode ..> PyFunction : creates
    PyFunction ..> PyFrame : creates

    PyCode --> PyCode.Layout : layout

    class PyCode <<Abstract>> {
        EnumSet~CodeFlag~ flags
        String co_filename
        String co_name
        Object[] consts
        String[] names

        co_code() PyBytes
        co_consts() PyTuple
        co_flags() int
        createFunction(...) PyFunction
        createFrame(func, locals) PyFrame
    }

    class PyCode.Layout <<Interface>> {
        localnames() Iterable~String~
        varnames() Iterable~String~
        cellvars() Iterable~String~
        freevars() Iterable~String~
        name(i) String
        isCell(i) String
        name(i) String
    }

    class PyFunction {
        Interpreter interpreter;
        PyDict globals;
        PyCell[] closure;
        Object[] defaults;
        PyDict kwdefaults;

        __call\_\_(Object[] args, String[] names) Object
    }

    class PyFrame {
        eval() Object
    }
```

Each time the `function` is called,
the special method `__call__()`
it creates a `frame` (a `PyFrame`)
matching the specification of the code and layout.
It processes Python argument lists
into the locations in the frame identified as parameters.
With the `PyFrame` created and so prepared,
the `PyFunction` will call the `eval()` method of the frame it created.
(Consult [Functions](functions.md) for a detailed account.)


## Subclasses Support CPython and JVM Byte Code

In our discussion of the `code-function-frame` pattern,
the Java classes representing `code` and `frame` were abstract.

In Jython, `code.co_code` may contain a JVM class definition, or
CPython byte code instructions.
We are able to execute both kinds of compiled code
without having to acknowledge the difference at the Python level.
Attributes are, as far as possible,
equivalent between the implementations for normal use.
Tools for examining compiled code (`dis`) will notice, of course.

We accomplish this flexibility using Java subclasses of `PyCode`,
one for Python 3.11 (exactly)
and one for Java 17 code.
(The latter srtill has a Python 3.11 flavour.)


### `PyCode` Subclasses

In the diagram that follows we outline key relationships,
and the common and specific attributes.

Instances of each Java class have Python type `code`.
We place attributes in the base `PyCode` that seem to be stable across
versions of Python,
and in the subclasses those specific to JVM or CPython implementation.
Attributes visible in Python API are mostly satisfied by functions,
and many of these actually get their answers from the `Layout` object.

```mermaid
classDiagram

    PyCode ..> PyFunction : creates
    PyFunction ..> PyFrame : creates

    PyCode <|-- CPython311Code
    PyCode <|-- JVM17Code

    PyCode.Layout <|-- Layout311
    CPython311Code --> Layout311 : layout
    JVM17Code --> Layout311 : layout


    class PyCode <<Abstract>> {
        EnumSet~CodeFlag~ flags
        String co_filename
        String co_name
        Object[] consts
        String[] names

        createFunction(...) PyFunction
        createFrame(func, locals) PyFrame

        co_code() PyBytes
        co_consts() PyTuple
        co_flags() int
        getLayout() PyCode.Layout
    }

    class CPython311Code {
        short[] wordcode
        int stacksize
        byte[] exceptiontable
        createFrame(func, locals) CPython311Frame
    }

    class JVM17Code <<Abstract>> {
        byte[] bytecode
        createFrame(func, locals) JVM17Frame
        constructorHandle
        fieldHandle
    }

    class PyCode.Layout <<Interface>> {
        localnames() Iterable~String~
        varnames() Iterable~String~
        cellvars() Iterable~String~
        freevars() Iterable~String~
        name(i) String
        isCell(i) String
        name(i) String
    }

    class Layout311 {
        int nvarnames;
        int ncellvars;
        int nfreevars;
        final String[] localnames;
        final byte[] kinds;
        int argcount;
        int posonlyargcount;
        int kwonlyargcount;
        int positionalCollector;
        int keywordCollector;
    }
```

Notice from the diagram that instances of the specialised classes
will produce instances of their specific `PyFrame` subclass,
but that the function object `PyFunction` is not itself specialised.

Code objects are typically produced by a compiler.
We expect there to be a Jython compiler from Python to JVM code,
that will also lead to an instance of `JVM17Code`,
to hold the class definition.
(That target class is always a subclass of `JVM17Frame`.)

At the time of writing, there is no Jython compiler.
There is a sufficient implementation of the `marshal` module
to create a `CPython311Code` object from a `.pyc` file
compiled using CPython 3.11,
and some hand-crafted examples of code for the JVM.


## Layout

The Python `code` object has attributes that list by name
the variables that will exist in a running frame object.

The organisation of the Python API reflects the actual structure of
the "fastlocals" storage (an array) in the CPython frame,
an implementation that was stable over many minor versions.
The implementation has changed somewhat,
but the attributes are API that tools expect to access.

We find it convenient to define an interface `PyCode.Layout` and
implementation classes able to translate between
the `frame` implementations internally and the required API.

The `Layout` provides some isolation between the Python API
on which `PyCode` is based and the actual organisation of a 
CPython frame in any given version.

Our implementation of `CPythonFrame`
differs somewhat from the CPytyon version,
and of `JVM17Frame` differs quite markedly,
although it presents a similar logical view of its variables.
For that reason, both code objects are able to use `Layout311`.



> [!NOTE]
> In all our diagrams,
> the attributes and methods shown are indicative,
> chosen to support the accompanying narrative.
> For the full description consult the Javadoc
> and the implementation (if necessary).


