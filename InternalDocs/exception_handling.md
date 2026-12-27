# Exception Handling

This note describes how the bytecode interpreter
must handle Python exceptions,
so that Python `try` statements work as they do in CPython 3.11.
Most of it is not implemented yet.
It records what CPython does, how that maps onto
`CPython311Frame.eval()`, and the decisions still open.

The reference for the CPython side is
`Objects/exception_handling_notes.txt`
and the labels `error:`, `exception_unwind:` and `exit_unwind:`
in `Python/ceval.c`, in a CPython 3.11 checkout.


## Two Stacks

A running Jython program has two call stacks,
and it helps to keep them apart.

The Python frame stack is a linked list of `PyFrame` objects
held by the `ThreadState` of the current thread.
`ThreadState.push()` makes a frame the top of the stack
and links it to the previous top through `PyFrame.back`.
`ThreadState.pop()` restores the previous top.
`locals()`, `globals()` and `exec()` read the frame at the top.

The Java call stack runs underneath it.
Each call from Python code to a Python function
is a Java call to `eval()` on a new frame,
so each Python frame being executed is also one
activation of `eval()` on the Java stack.
A Python exception is a Java exception (a `PyBaseException`),
so when it leaves one Python frame for its caller
it is thrown out of one `eval()`
and caught in the `eval()` that made the call.

CPython 3.11 does not recurse in C for a call from Python to Python,
but the observable behaviour is the same,
and the steps below are the same one frame at a time.


## The Exception Table

Python 3.11 has "zero-cost" exception handling.
A `try` statement compiles to no instructions on entry or exit.
Instead the code object has an exception table
(`co_exceptiontable`, kept as `CPython311Code.exceptiontable`)
mapping ranges of instructions to the handler for that range.
For example, CPython compiles

```python
try:
    x = 1 / n
except ZeroDivisionError as e:
    x = 0
```

so that the division is covered by an entry like
`4 to 12 -> 18 [0]`.
If any instruction from offset 4 to 12 raises,
the interpreter goes to offset 18,
with the value stack cut back to depth 0.
Run `dis.dis()` on CPython 3.11 to see the table for any source.

Each entry has five parts:

1. start offset (inclusive),
2. end offset (exclusive),
3. target (the handler),
4. stack depth to restore,
5. `lasti`: whether to push the offset of the instruction that raised.

`dis` prints `lasti` only when it is set,
so the entry above has it clear.
The entry covering this example's handler has it set,
and `dis` shows it as `18 to 26 -> 54 [1] lasti`.

The table is packed in a variable-length encoding
described in `exception_handling_notes.txt`,
and looked up by `get_exception_handler()` in `ceval.c`.
Depth and `lasti` share one number, `(depth << 1) | lasti`,
so every entry holds the flag, whatever `dis` shows.
The entry is stored as start, size, target and that number:
the end is not stored, but is start + size.

Offsets in the table count 16-bit code units,
which is exactly what `ip` counts in `CPython311Frame`
(`dis` shows bytes, which are twice as many).
`dis` also prints an inclusive end,
the offset of the last code unit in the range,
although the end in the table is exclusive.
So `4 to 12 -> 18 [0]` is start 2, size 5, target 9 in the table,
and its end is 7, not 6.
In general `dis` prints `2 * end - 2`.
Jython keeps the inline cache entries in `wordcode`,
so no translation is needed.


## What CPython Does When an Instruction Raises

In CPython 3.11, an instruction that raises jumps to `error:`,
where step 1 below begins.
Three instructions that re-raise an exception
jump to `exception_unwind:` instead, and so begin at step 2:
`RERAISE`, `RAISE_VARARGS` when it executes a bare `raise`,
and `END_ASYNC_FOR` when the exception is not `StopAsyncIteration`.
The steps are:

1. **Record the frame in the traceback.**
   `PyTraceBack_Here(frame)` adds a traceback entry for this frame
   to the exception being raised.
   This happens in every frame the exception passes through,
   not only the one where it was raised,
   so the traceback grows by one entry per frame as it propagates.
2. **Look for a handler.**
   At `exception_unwind:`, the offset of the instruction that raised
   is looked up in the exception table.
3. **If there is a handler,** the interpreter
   pops the value stack to the entry's depth,
   pushes the offset of the instruction that raised if `lasti` is set,
   pushes the exception,
   and continues at the target.
   The frame stays on the stack.
4. **If there is no handler,** the interpreter
   clears the value stack and, at `exit_unwind:`,
   unlinks the frame from the thread state
   (`cframe.current_frame = dying->previous`)
   and returns to the caller with the exception set.

So CPython pops the frame when an exception leaves it,
just as it does on a normal return.
A frame survives in the traceback,
not on the thread's frame stack.


## Mapping This onto `CPython311Frame.eval()`

The interpreter loop has a `try` inside the `while` loop
and its `catch` clauses already come in the right places.
At present, each catch reports the exception and throws to the caller.

Nothing pops the frame, on any path.
`eval()` pushes the frame on entry,
but the matching `ThreadState.get().swap(back)` after the loop
is commented out,
so a frame stays on the thread's stack after a normal return too,
and `locals()` or `globals()` in the caller then read the dead frame.
The pop belongs in a `finally`,
so that it happens however `eval()` exits:
a normal return, a Python exception with no handler,
or an `InterpreterError`.
The `try` must begin straight after the push, not at the loop,
because the set-up code between them can also throw
(`localsMapOrNull()`, for example, may overflow the Java stack).

Steps 1 to 3 belong in the `PyBaseException` catch,
which must stay inside the loop
so that it can resume the loop at a handler.
Step 4 is to throw, and the `finally` does the pop.
In outline:

```java
ThreadState tstate = ThreadState.get();
PyFrame<? extends PyCode> caller = tstate.frame; // top of stack on entry
PyBaseException handled = tstate.handled;        // being handled on entry
tstate.push(this);
try {
    // ... set-up code, including localsMapOrNull() ...
    while (true) {
        try {
            // ... dispatch one instruction ...
        } catch (PyBaseException pye) {
            int raised = ip - 1;                 // instruction that raised
            int lasti = raised;                  // offset to report
            if (reraise) {                       // re-raising: skip step 1
                if (reraiseLasti >= 0) { lasti = reraiseLasti; }
                reraise = false;
                reraiseLasti = -1;
            } else {
                pye.addTraceback(this, lasti);   // step 1
            }
            kwnames = null;                      // as CPython at error:
            ExceptionHandler h = code.findHandler(raised); // step 2
            sp = h == null ? 0 : h.depth;
            Arrays.fill(s, sp, s.length, null);  // clear the value stack
            if (h == null) { throw pye; }        // step 4
            // step 3
            if (h.lasti) { s[sp++] = lasti; }
            s[sp++] = pye;
            ip = h.target;
            opword = wordcode[ip++] & 0xffff;
            oparg = opword & 0xff;
            // fall out of the catch and round the loop at the handler
        }
    }
} finally {
    tstate.handled = handled;                    // every exit
    tstate.frame = caller;                       // not tstate.pop()
}
```

`addTraceback`, `findHandler`, `ExceptionHandler`,
`reraise`, `reraiseLasti` and `ThreadState.handled`
are proposed names, not existing code.
`handled` is explained in "The Exception Being Handled" below.

Points to get right:

* **The offset that raised.**
  When an instruction raises, `ip - 1` must be the offset of that
  instruction's own code unit.
  That holds today because each case reads its argument,
  does its work, and only then skips its inline cache entries
  (`ip += Opcode311.INLINE_CACHE_ENTRIES_...`).
  A case that skips its cache entries before the work can raise
  would report the wrong offset and could miss its handler.
  After `EXTENDED_ARG`, `ip - 1` is the instruction itself,
  which is what CPython uses too.
* **Decoding the table.**
  Decode `exceptiontable` once per code object, when first needed,
  into arrays of start, end, target, depth and lasti.
  Port `parse_varint()` and `get_exception_handler()` from `ceval.c`.
  Entries are in order, so a binary search works.
  A unit test can compare the decoded table with the one
  CPython's `dis` prints for the same example,
  allowing for its byte offsets and inclusive end (see above).
* **Clearing the value stack.**
  Set the slots to `null` so they do not keep objects alive,
  whether or not there is a handler:
  the frame, and so its `valuestack`, lives on in the traceback.
  Clear to the end of the array, not just down from `sp`.
  The instruction that raised may already have popped its operands
  (`s[--sp]`, or `sp -= oparg + 2` in `CALL`),
  which moves `sp` but leaves the references above it.
* **Resetting `kwnames`.**
  `KW_NAMES` sets `kwnames` for the `CALL` that follows,
  and `CALL` clears it only after the call returns.
  If the call raises, `kwnames` still holds the names.
  A call *without* keywords in the handler then passes them on:
  after `f(a=1)` raises, `g(2)` is called as `g(a=2)`,
  with no error at the point of the mistake.
  A call with keywords fails `assert (kwnames == null)` in `KW_NAMES`,
  but with assertions off it is correct,
  since `KW_NAMES` overwrites the stale names.
  A regression test should therefore make a positional call in the handler.
  CPython clears `call_shape.kwnames` at `error:` for the same reason,
  so the catch must set `kwnames = null`.
* **Re-raising does not start again at step 1.**
  `RERAISE` ends a `finally` copy or a handler that does not match,
  and a bare `raise` (`RAISE_VARARGS 0`) re-raises
  the exception being handled.
  That exception normally has its traceback entry for this frame already,
  so both jump straight to `exception_unwind:`, past `PyTraceBack_Here`.
  `END_ASYNC_FOR` must do the same, when `async for` is implemented,
  for an exception that does not simply end the loop.
  If they went through step 1,
  `try: 1/0` with a `finally` would show the line twice in the traceback.
  (A bare `raise` in a function called from the handler
  skips step 1 too, so that function is missing from the traceback.)
  A bare `raise` with no exception to re-raise
  is an ordinary `RuntimeError`, and does start at step 1.
  The outline does this with a flag, `reraise`,
  that these cases set before they throw;
  a separate entry point to steps 2 to 4 would also do.
* **The offset saved for `RERAISE`.**
  When its argument is not zero,
  `RERAISE` sets `frame->prev_instr` from the `lasti`
  saved on the stack below the exception,
  at `PEEK(oparg + 1)` before the exception is popped.
  `RERAISE 0` has no saved offset to read, and keeps its own.
  In the outline, `RERAISE` sets `reraiseLasti`
  only when its argument is not zero.
* **Look up the handler by the instruction that raised.**
  The saved offset is only what the frame reports as its position,
  and what is pushed if the new handler's entry has `lasti` set.
  The lookup always uses the offset of the `RERAISE` itself
  (`INSTR_OFFSET()-1` at `exception_unwind:`).
  Looking up the saved offset would never end:
  the cleanup code after a handler finishes with `RERAISE 1`,
  and its saved offset lies in the range
  that the same cleanup code handles.
* **Popping the frame.**
  As above, in the `finally` of a `try` that starts straight after the push,
  never in one catch clause only.
  Restore the saved top of the stack by assignment,
  rather than by calling `ThreadState.pop()`.
  When the Java stack is exhausted,
  that call can itself throw `StackOverflowError`,
  leaving the dead frame on the thread's stack.
  Since `pop()` removes whatever frame is on top,
  every outer `eval()` would then remove the wrong one.
  An assignment makes no call, and does not depend on
  the frames above having been removed correctly.


## The Traceback

`PyBaseException` already has a `traceback` field,
but it is private, nothing sets it,
and there is no `traceback` type yet.
Nor is it exposed to Python as `__traceback__`,
although its Javadoc says so.
Nor are `context`, `cause` and `suppressContext` exposed
(`__context__`, `__cause__` and `__suppress_context__`).

A traceback is a linked list of entries,
each holding `tb_frame`, `tb_lasti`, `tb_lineno` and `tb_next`.
Each frame the exception passes through puts a new entry
in front of the list (compare `_PyTraceBack_FromFrame` in `traceback.c`),
so the list runs from the outermost frame to the one that raised,
the order in which a traceback is printed.
`tb_lasti` is a byte offset, as `dis` shows,
so it is twice the code-unit offset passed to `addTraceback` in the outline
(`_PyTraceBack_FromFrame` multiplies by `sizeof(_Py_CODEUNIT)`).
The `lasti` pushed on the value stack for `RERAISE`
stays in code units.
`tb_lineno` comes from `tb_lasti` and the code object's line table
(`CPython311Code.linetable`), and can be computed only when asked for.

CPython keeps the traceback beside the exception
while it unwinds and attaches it to the exception at a handler.
Jython can attach it to the exception object as it goes,
since the exception object is what is thrown.
`raise e` of an exception that already has a traceback
continues that traceback, as in CPython
(`_PyErr_SetObject()` in `errors.c` starts from `e.__traceback__`).

A frame in a traceback outlives its execution.
CPython keeps the link to the caller for a frame object
that is still referenced (`take_ownership()` in `Objects/frame.c`),
so that `tb_frame.f_back` works.
The `finally` in the outline leaves `PyFrame.back` alone,
so the same works in Jython.
(`ThreadState.pop()` would set it to `null`.)
A generator's frame is pushed more than once,
and `push()` asserts that `back` is `null`,
so generators will have to clear it when they suspend.


## The Exception Being Handled

Inside an `except` block, CPython keeps track of
the exception being handled.
That is what `sys.exc_info()` returns,
what a bare `raise` re-raises,
and what becomes the `__context__` of a new exception
raised during handling.

In CPython 3.11 this is `tstate->exc_info`.
`PUSH_EXC_INFO`, the first instruction of a handler,
saves the previous value on the value stack
and makes the new exception current.
`POP_EXCEPT` at the end of the handler restores the saved value.
When an exception is raised, `_PyErr_SetObject()` in `errors.c`
sets its `__context__` from the current value, with two guards:

* If the new exception is the one being handled,
  as in `except E as e: raise e`, its context is left alone.
  Otherwise it would become its own context.
* If the new exception is already in the context chain
  of the one being handled, the chain is cut just before it,
  so that setting the context does not make a cycle.

The context is set once, where the exception is raised.
For Jython, that is in `RAISE_VARARGS` (not a bare `raise`)
and wherever Java code raises a Python exception.
Most Java code uses `PyErr.format()`, but not all:
`AbstractPyIterator.__next__()` creates its `StopIteration`
directly with `PyStopIteration::new`.
CPython sets the context there too, when Python calls `__next__()`
(`wrap_next()` in `typeobject.c`).
So the context should be set in one helper, with the guards above,
that `RAISE_VARARGS`, `PyErr.format()` and any such code all use.
The context must not be set in the catch in `eval()`.
That runs again in each frame the exception passes through,
where the exception being handled may be a different one,
and would overwrite the right context.

Jython needs the equivalent of `exc_info` in `ThreadState`
(`handled` in the outline).
`POP_EXCEPT` alone is not enough to restore it.
An `InterpreterError` bypasses every Python handler,
including the clean-up code that contains `POP_EXCEPT`.
In the REPL, which survives an `InterpreterError`,
an unimplemented opcode in an `except` block would then leave
its exception current for every later statement.
So `eval()` saves the value on entry
and restores it in the `finally` that pops the frame.
Generators and coroutines keep their own,
which matters only when they are implemented.


## Exceptions That Are Not Python Exceptions

The catches after the `PyBaseException` one
deal with Java exceptions, which CPython never sees.
They need a policy, and it is not decided yet:

* **`InterpreterError` and `AssertionError`** are Jython bugs.
  They must never reach a Python handler,
  or `except Exception:` would hide them.
  They should keep propagating straight out, popping each frame.
  `MissingFeature` is an `InterpreterError`, so it does the same.
* **`StackOverflowError`** is the Java form of deep recursion.
  It could become `RecursionError`,
  "maximum recursion depth exceeded", which Python code can catch.
* **`OutOfMemoryError`** could become `MemoryError`.
* **Other Java exceptions**, from Java code called from Python.
  Jython 2 let Python code catch these.
  Until that is decided they become `InterpreterError`, as now.

Once converted, an exception goes through the same steps 1 to 4
as one raised by Python.


## Reporting

At present each frame prints the exception to `System.err`
as it passes through,
so an exception raised three calls deep is printed three times.
`Repl.execute()` relies on this and prints nothing itself.

Once exceptions are handled in Python,
an exception that is caught must not be printed at all.
Printing then belongs to whoever receives the exception at the top
(`Repl`, or a future `main`), with its traceback,
and the `println` in the catch clauses goes.


## Opcodes

None of these opcodes are implemented yet.
Besides them, CPython 3.11 compiles these statements with
`COPY` and the conditional jumps, which already exist.

| Opcode | Used for |
|---|---|
| `RAISE_VARARGS` | `raise`, `raise X`, `raise X from Y` |
| `PUSH_EXC_INFO` | entry to every handler |
| `POP_EXCEPT` | normal exit from a handler |
| `CHECK_EXC_MATCH` | `except T:` |
| `RERAISE` | re-raise at the end of a handler or `finally` |
| `LOAD_ASSERTION_ERROR` | `assert` |
| `BEFORE_WITH`, `WITH_EXCEPT_START` | `with` |
| `SWAP` | `return` of a computed value inside `except` or `with`, and `except*` |
| `CHECK_EG_MATCH`, `PREP_RERAISE_STAR` | `except*` |
| `END_ASYNC_FOR` | end of `async for` (deferred until there are coroutines) |

`finally` needs no opcode of its own:
the compiler copies its body into the normal and exceptional paths.


## Suggested Order of Work

1. Decode the exception table, with a unit test against `dis`.
2. Pop the frame in a `finally`.
   This is worth doing by itself,
   since `locals()` and `globals()` are wrong after any call until it is done.
3. Add the exception types to `builtins`.
   `BuiltinsModule` has none at present,
   so `except IndexError:` would end in a `NameError`.
   Define those this note relies on that `PyExc` lacks:
   `RuntimeError` (for a bare `raise` with nothing to re-raise),
   `RecursionError`, `AssertionError` and `MemoryError`.
4. Implement `RAISE_VARARGS`, `PUSH_EXC_INFO`, `POP_EXCEPT`,
   `CHECK_EXC_MATCH`, `RERAISE` and `SWAP`,
   and the handler lookup in the `PyBaseException` catch.
   `PUSH_EXC_INFO` and `POP_EXCEPT` need `ThreadState.handled`,
   saved and restored by `eval()`.
   In the same change, remove the `println` from that catch,
   or caught exceptions will be printed,
   and make `Repl.execute()` print the exception instead.
   Then `try`/`except`/`finally` work,
   and `core/src/test/pythonExample` examples can test them.
5. Use the exception being handled:
   `sys.exc_info()`, bare `raise`, `__context__` and `__cause__`.
   Expose `__context__`, `__cause__` and `__suppress_context__`
   on `PyBaseException`, and let the runtime set the fields.
6. Add the `traceback` type, expose `__traceback__`,
   build tracebacks during unwinding,
   and print them at the top level with the exception.
7. `assert`, `with`, and then `except*`.
8. Decide the policy for Java exceptions.
