# Frames

Each call to a Python function has an activation record, commonly known as a
"frame". It contains information about the function being executed, consisting
of three conceptual sections:

* Local variables (including arguments, cells and free variables)
* Evaluation stack
* Specials: The per-frame object references needed by the VM, including
  globals dict, code object, instruction pointer, stack depth, the
  previous frame, etc.

Another way to put this is that an instance of the frame class
contains the state of one execution of a function or module.
We therefore encapsulate the behaviour (`eval()` method),
which is the interpreter or the compiled Python,
in the same object as all the state.
In this way, the storage used by the executing code,
and all supporting state,
is accessible as fields of the object, implicitly relative to `this`.

Frames form a stack by means of their `back` reference.
The stack is owned by the current thread
(one frame stack for each Python thread).
Handling an exception involves unwinding this stack until
execution can continue in some frame where the code specifies a handler,
or has to be terminated.
A frames are also the state of a generator between calls to `__next__()`.
Refer to the separate (planned) articles on those subjects.

The design of the Jython frame object is based on
the CPython frame implementation,
but without the optimisations (complexities) added between 3.8 and 3.11.
We do not have distinct `_PyInterpreterFrame` and `PyFrameObject` equivalents:
there is simply `PyFrame`, which has the Python type `frame`.

However, as we have with `PyCode`,
we address our need to execute both CPython byte code and
Python compiled to JVM code,
by specialisation.
Subclasses of `PyFrame` exist that identify as Python type `frame`:
`Python311Frame` and `JVM17Frame`.

```mermaid
classDiagram

    PyFrame --> PyFrame : back
    PyFunction --> PyCode : code
    PyFrame --> PyFunction : func

    PyFrame <|-- CPython311Frame
    PyFrame <|-- JVM17Frame    

    class PyFrame <<Abstract>> {
        eval() Object
    }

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

    class PyFunction {
        Interpreter interpreter;
        PyDict globals;
        PyCell[] closure;
        Object[] defaults;
        PyDict kwdefaults;
    }

    class CPython311Frame {
        CPython311Code code
        eval() Object
    }

    class JVM17Frame <<Abstract>> {
        code JVM17Code
        eval() Object
        body() Object
    }
```

## The `CPython311Frame`

`CPython311Frame` is the frame created by a `CPython311Code`,
and interprets the CPython byte code that it holds.
The method `CPython311Frame.eval()` contains a loop around a switch statement
very much like the one in CPython's `ceval.c`.

```mermaid
classDiagram

    PyFrame <|-- CPython311Frame
    CPython311Frame --> CPython311Code : code    
    CPython311Code --> Layout311 : layout    
    PyCode <|-- CPython311Code
    PyCode.Layout <|.. Layout311

    class PyFrame <<Abstract>> {
        eval() Object
    }

    class CPython311Frame {
        eval() Object
    }

    class PyCode <<Abstract>> {
        EnumSet~CodeFlag~ flags
        co_filename
        co_name
        consts
        names

        co_code() PyBytes
        co_consts() PyTuple
        co_flags() int
        createFunction(...) PyFunction
        createFrame(func, locals) PyFrame
    }

    class CPython311Code {
        short[] wordcode
        int stacksize
        byte[] exceptiontable
        createFrame(func, locals) CPython311Frame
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
        String[] localnames;
        byte[] kinds;
        int argcount;
    }
```


### `Layout311`

We introduced the `Layout` interface
in out [discussion of code objects](code_objects.md),
as a way to support the required API
that describes arguments and other variables
in the frame that is created by the `code` object,
despite variations in the implementation of the `frame`.

`Layout311` is an implementation oriented to CPython 3.11,
in which the local and cell variables occur in a single array,
and a second array tells us their "kind" (cell, free, or fast).
This and other metadata it contains allows the code object to create
a wrapper on the frame whereby
a function places arguments into the frame before calling `eval()`.



## The `JVM17Frame`

`JVM17Frame` is the frame created by a `JVM17Code`, but
(unlike the model of the previous section)
`JVM17Frame` is abstract.
Apart from that detail, the picture is the same as the last one. 

```mermaid
classDiagram

    PyFrame <|-- JVM17Frame
    JVM17Frame --> JVM17Code : code    
    JVM17Code --> Layout311 : layout    
    PyCode <|-- JVM17Code
    PyCode.Layout <|.. Layout311

    class PyFrame <<Abstract>> {
        eval() Object
    }

    class JVM17Frame <<Abstract>> {
        eval() Object
        body() Object
    }

    class PyCode <<Abstract>> {
        EnumSet~CodeFlag~ flags
        co_filename
        co_name
        consts
        names

        co_code() PyBytes
        co_consts() PyTuple
        co_flags() int
        createFunction(...) PyFunction
        createFrame(func, locals) PyFrame
    }    

    class JVM17Code <<Abstract>> {
        byte[] bytecode
        createFrame(func, locals) JVM17Frame
        MethodHandle constructorHandle
        VarHandle[] fieldHandle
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
        String[] localnames;
        byte[] kinds;
        int argcount;
    }
```
The interesting divergence is that while `CPython311Frame.eval()` is
an interpreter like CPython's, reading word code,
there is nothing like that in `JVM17Frame.eval()`.
It just dispatches to `body()` and expects a result (or an exception). 

Subclasses of `JVM17Frame` are created by the compiler,
from each module body or function that it processes,
in order to represent:
* The behaviour of the function or module
  as the definition of a method `body()`.
* The local and cell variables of a function
  as fields of the class.

The `co_code` attribute of a `code` object implemented as a `JVM17Code`
contains the class definition (Java byte code) of
such a `JVM17Frame` subclass.
This byte code defines:
* A constructor which delegates its arguments to `JVM17Frame()`.
* Field declarations for the local and cell variables.
* A method `body()` giving a definition to `JVM17Frame.body()`.

When a function is invoked,
it instantiates the frame (by a call to the constructor),
fills those variables that are parameters by invoking setters on them,
and then calls `eval()` which calls `body()`.
See the description of a call in [Functions](functions.md).

We show a couple of hypothetical examples in the next diagram

```mermaid
classDiagram

    PyFrame <|-- JVM17Frame
    JVM17Frame <|-- _Frame_1
    JVM17Frame <|-- _Frame_2

    class PyFrame <<Abstract>> {
        eval() Object
    }

    class JVM17Frame <<Abstract>> {
        eval() Object
        body() Object
    }

    class _Frame_1 {
        body() Object
        Object a
    }

    class _Frame_2 {
        body() Object
        Object x
        PyCell y
    }
```


## CPython Reference Material

> [!NOTE]
> There are sections in these documents for which
> we should probably add a counterpart here.

[The Frame Stack](https://github.com/python/cpython/blob/3.11/Objects/frame_layout.md) in CPython 3.11 source.

[Frames](https://github.com/python/cpython/blob/main/InternalDocs/frames.md) in latest CPython Internal Docs.

