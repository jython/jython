# Functions

A `function` object  (class `PyFunction`) is a built-in callable Python type
that wraps executable code compiled from Python.
It is most often created by a `def` statement.

Built-in functions and methods (defined in Java)
are represented by a different class (`PyJavaFunction`)
and by various descriptor classes.


## Definition

The Python function definition (`def`)
is an executable statement that references a `code` object
(see [Code Objects](code_objects.md)).
The `code` object contains the compiled form of the function body
and static information from the function header.
The code object referenced is found in the `co_consts` tuple
of the currently executing code object.

This is not all we need to create the function object, however.
The running code supplies globals, a closure (its cell variables), and
the default values of positional and keyword arguments.
The additional information at the `def` statement must be consistent with
the layout defined by the code object,
but as they are derived from the same Python source,
normally they match.


## Construction

Definition of a function creates an instance of `PyFunction`,
which holds the context information from the definition and
a reference to the code object.
When a code object is executed with `exec()` or `eval()`,
a no-argument function is implicitly created.

During construction, `PyFunction` creates an argument parser (`ArgParser`)
from the layout and defaults provided in the function definition.
This is in preparation for a call (next section).

```mermaid
classDiagram

    PyFunction --> PyCode : code
    PyFunction --> ArgParser: argParser
    PyFunction ..> FrameWrapper: creates
    ArgParser ..> FrameWrapper: uses
    PyFunction ..> PyFrame : creates
    FrameWrapper --> PyFrame: frame

    PyCode --> PyCode.Layout : layout

    class PyCode <<Abstract>> {
        EnumSet~CodeFlag~ flags
        String name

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

        __call\_\_(args, names) Object
    }

    class PyFrame {
        eval() Object
        getWrapper(): FrameWrapper
    }

    class ArgParser {
        String name;
        List~String~ parameters;
        int regargcount;
        int argcount;
        int posonlyargcount;
        int kwonlyargcount;
        Object[] defaults;
        Map kwdefaults;

        parseToFrame(FrameWrapper fw, args, names) void
    }

    class FrameWrapper <<Abstract>> {
        setLocal(i, o)
    }
```
(You may have to use the pop-out button **↔**
to render this diagram on GitHub.)

## `ArgParser`

The `ArgParser` is a class we use repeatedly in the codebase
to copy arguments presented in a standard call (`args` and `names`),
or as a tuple and dictionary (`*args` and `**kwargs`),
into locations in an activation frame or Java argument array.
It takes into account positional only and keyword only parameters,
default values, and collector arguments where they exist,
basically all the complexities of the Python call.

In fact, the `ArgParser` comes in two parts.
`ArgParser` itself chooses what should be placed in each parameter,
identifying the parameter by a logical index.
(The index convention reflects the layout of a CPython 3.11 frame.)
Placing the value in the parameter is the job of a `FrameWrapper`.
`ArgParser` provides an implementation of `FrameWrapper`
suitable for wrapping a plain array of `Object`, with the obvious semantics.

> [!NOTE]
> It may be more accurate to say that the logical indexing in `ArgParser`
> reflects the CPython 3.8 frame, against which it was originally developed,
> or simply the Python data model of `code` objects.
> When we interpret other versions of CPython byte code,
> a changed frame organisation is likely to be visible in the opcodes.
> We may have to adapt our CPython frame, but maybe not our JVM one.
> The `Layout` classes *may* be a sufficient tool to deal with this variety.


## Call

`PyFunction` defines a `__call__` special method
with the standard (for Jython) signature:
```
Object __call__(Object[] args, String[] names) throws Throwable
```
This makes it a callable object.

Each time the `function` is called,
the special method `__call__()` creates a `frame` (a `PyFrame`)
matching the specification of the code and layout.
For this it goes via `code.createFrame()`,
since only the code object knows whether
a `CPython311Frame` or `JVM17Frame` is required.
Local variables and cells in the frame are empty at this point.

`__call__()` now uses the `ArgParser` to process the Python argument list
into the locations in the frame that the layout identified as parameters.
For this it needs to wrap the frame, using a call to `PyFrame.getWrapper()`.

When the frame is a `CPython311Frame`,
the array wrapper provided by `ArgParser` is sufficient.
When the frame is a `JVM17Frame`,
a special wrapper is provided that gets private access to
the fields of the particular subclass of `JVM17Frame`,
and which the `JVM17Code` instance that created it ultimately supplies.

The function then calls the `ArgParser`, handing it the wrapper,
to process the actual arguments and place them in the frame.

With the `PyFrame` created and so prepared,
the `PyFunction` will call the `eval()` method of the frame it created, 
and we quickly enter the new execution context.

### Efficiency

The process as described is completely general.

In cases where the function is simple enough
(has a small number of positional parameters),
and the call correctly matches the signature,
it should be possible to avoid most of the work,
going directly to a call on the frame object.
The slow path has to remain,
so that `ArgParser` can create a proper error message,
at which point we don't care about speed.
This is undeveloped at the time of writing. 


> [!NOTE]
> In all our diagrams,
> the attributes and methods shown are indicative,
> chosen to support the accompanying narrative.
> For the full description consult the Javadoc
> and the implementation (if necessary).
