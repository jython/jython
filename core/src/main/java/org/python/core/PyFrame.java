// Copyright (c)2026 Jython Developers.
// Licensed to PSF under a contributor agreement.
package org.python.core;

import java.lang.invoke.MethodHandles;
import java.util.Map;

import org.python.core.ArgParser.FrameWrapper;
import org.python.types.Exposed;
import org.python.types.FastCall;
import org.python.types.TypeSpec;
import org.python.types.WithClass;

/**
 * A {@code PyFrame} is the context for the execution of code. Different
 * concrete sub-classes of {@code PyFrame} and {@link PyCode} exist to
 * execute different compiled representations of Python code and classes
 * of function. For example, there is one for CPython 3.11 byte code and
 * another for Java byte code compiled from Python. The type of code
 * object supported is the parameter {@code C} to the class.
 * <p>
 * In order that argument processing may be uniform irrespective of
 * concrete type, a {@code PyFrame} presents an abstraction that has the
 * parameters laid out in an array. For example, given the function
 * definition:<pre>
 * def func(a, b, c=3, d=4, /, e=5, f=6, *aa, g=7, h, i=9, **kk):
 *     u, v, w, x = b, c, d, e
 *     return u
 * </pre> the layout of the variables in a frame could be this:
 * <table class="framed-layout" style="border: none;">
 * <caption>A Python {@code frame}</caption>
 * <tr>
 * <td class="label">frame</td>
 * <td>a</td>
 * <td>b</td>
 * <td>c</td>
 * <td>d</td>
 * <td>e</td>
 * <td>f</td>
 * <td>g</td>
 * <td>h</td>
 * <td>i</td>
 * <td>aa</td>
 * <td>kk</td>
 * <td>u</td>
 * <td>v</td>
 * <td>w</td>
 * <td>x</td>
 * </tr>
 * <tr>
 * <td class="label" rowspan=2>code</td>
 * <td colspan=6>argcount</td>
 * <td colspan=3>kwonlyargcount</td>
 * <td>*</td>
 * <td>**</td>
 * <td colspan=4></td>
 * </tr>
 * <tr>
 * <td colspan=4>posonlyargcount</td>
 * <td colspan=13></td>
 * </tr>
 * <tr>
 * <td class="label" rowspan=2>function</td>
 * <td colspan=2 style="border-style: none;"></td>
 * <td colspan=4>defaults</td>
 * </tr>
 * <tr>
 * <td colspan=4 style="border-style: none;"></td>
 * <td colspan=5 style="border-style: dashed;">kwdefaults</td>
 * </tr>
 * </table>
 * <p>
 * The last two rows of the table show where default arguments are
 * supplied by the function object during each call. {@code defaults}
 * apply in the position shown, in order, while {@code kwdefaults} (in a
 * map) apply to keywords wherever the name matches a keyword parameter
 * or a positional (but not positional-only) parameter. The names in the
 * top row are variables to which the frame gives (logical) spaces.
 * Variables in the frame have different designations according to their
 * function, representation and origin. An important distinction is
 * between those that store a reference to their value directly, and
 * those that reference a {@link PyCell cell} shared with another frame.
 * <p>
 * We caution the reader that while Python has gradually clarified the
 * terms it uses to refer to variables in a frame, the names of the
 * attributes of {@code frame} and {@code code} objects were chosen
 * incrementally, long before that and are often misleading. Evidently
 * there are more than {@code code.co_argcount} arguments (meaning
 * parameters, really), {@code frame.f_locals} names more than just the
 * "local variables", and not all the variables are named in
 * {@code co_varnames}.
 *
 * @implNote In CPython, the equivalent {@code PyFrameObject}
 *     ({@code struct _frame}) is a Python object that is largely a
 *     proxy for a private {@code _PyInterpreterFrame}, a non-Python
 *     object that may exist independent of any {@code PyFrameObject},
 *     and is created first. This supports optimisations in CPython, by
 *     fast allocation of the interpreter frame in the current
 *     {@code PyThreadState}, but we haven't found a reason to copy this
 *     pattern in Java.
 *
 * @implNote A Python frame is not callable, but we implement
 *     {@link FastCall} to enable custom frame subclasses to provide a
 *     fast path in {@code function.__call__}.
 *
 * @param <C> The type of {@code PyCode} that this frame executes
 */
public abstract class PyFrame<C extends PyCode> implements WithClass, FastCall {

    /** The Python type {@code frame}. */
    public static final PyType TYPE = PyType.fromSpec( //
            new TypeSpec("frame", MethodHandles.lookup()));

    /** Frames form a stack by chaining through the back pointer. */
    PyFrame<? extends PyCode> back;

    /** Function of which this is a frame. */
    final PyFunction func;

    /**
     * Local context (name space) of execution. (Assign if needed.) This is
     * allowed to be any type, but if it is ever actually used, the
     * interpreter will expect it to support the mapping protocol.
     */
    Object locals;

    /**
     * Foundation constructor on which subclass constructors rely. This
     * provides a "loose" frame that is not yet part of any stack until
     * explicitly pushed (with {@link ThreadState#push(PyFrame)}). In
     * particular, the {@link #back} pointer is {@code null} in the
     * newly-created frame.
     * <p>
     * A frame always belongs to an {@link Interpreter} via its function,
     * but it does not necessarily belong to a particular
     * {@code ThreadState}.
     *
     * @param func defining the code and globals
     */
    protected PyFrame(PyFunction func) { this.func = func; }

    @Override
    public PyType getType() { return TYPE; }

    /**
     * Get the code object this frame is executing, exposed as read-only
     * {@code f_code}. A {@code frame} must have its own final copy because
     * it is possible to change the code object that defines {@link #func}
     * but the frame should continue to reference the code that created it.
     *
     * @return the code object this frame is executing.
     */
    @Exposed.Getter("f_code")
    abstract C getCode();

    /**
     * Get the interpreter that defines the import context when executing
     * code.
     *
     * @return Interpreter that defines the import context.
     */
    Interpreter getInterpreter() { return func.getInterpreter(); }

    /**
     * The built-in objects, exposed as read-only {@code f_builtins}. This
     * is the built-ins supplied by {@link #func}, often the {@code dict} of
     * the {@code builtins} module of the {@link Interpreter} that created
     * it, or another {@code dict}, but may be any object. It will be
     * accessed using the Python mapping protocol when interpreting byte
     * code, at which point an error may be raised. Not {@code null}.
     *
     * @return the built-in objects.
     */
    @Exposed.Getter("f_builtins")
    Object getBuiltins() { return func.builtins; }

    /**
     * Get the global context (name space) against which this frame is
     * executing, exposed as read-only (but mutable) attribute
     * {@code f_globals}. This is the name space supplied by {@link #func}.
     * Not {@code null}.
     *
     * @return the global name space.
     */
    @Exposed.Getter("f_globals")
    PyDict getGlobals() { return func.globals; }

    /**
     * Get the local <i>and closure</i> variables (name space) against which
     * this frame is executing, exposed as read-only (but mutable) attribute
     * {@code f_locals}. Not {@code null}.
     *
     * @return the local name space.
     */
    @Exposed.Getter("f_locals")
    Object getLocals() {
        fastToLocals();
        return locals;
    }

    /**
     * Return a suitable mechanism to set the parameter local variables with
     * values from the arguments and defaults held in the {@code function}
     * object. This will be called during the Python function call that
     * brings this frame into existence, between the initial construction
     * and the call to {@link #eval()}.
     * <p>
     * The work of assigning values is mostly done by an {@link ArgParser},
     * but it needs an abstracted mechanism, the {@link FrameWrapper}, that
     * allows it actually to set variables independent of the
     * {@code PyFrame} implementation. This method must be implemented by
     * each specialisation of {@code PyFrame}.
     *
     * @return a wrapper with access to initialise arguments
     */
    abstract FrameWrapper getWrapper();

    // slot methods --------------------------------------------------

    @SuppressWarnings("unused")
    private Object __repr__() { return toString(); }

    @SuppressWarnings("unused")
    private Object __str__() { return toString(); }

    // Java API ------------------------------------------------------

    @Override
    // Compare CPython frame_repr in frameobject.c
    public String toString() {
        PyCode code = getCode();
        int lineno = code.firstlineno;
        if (lineno == 0) { lineno = -1; }
        String file = code.filename, q = "'";
        if (file == null) { file = ""; q = ""; }
        return String.format("<frame at %#x, file %s%s%s, line %d, code %s>", Py.id(this), q, file,
                q, lineno, code.name);
    }

    /**
     * Provide {@link #locals} as a Java Map. This does not re-compute
     * {@code locals} as a dictionary in the way of {@link #fastToLocals()},
     * but only dresses an existing value as a Java {@code Map} (if it is
     * not {@code null}).
     *
     * @return as a Java {@code Map}
     */
    Map<Object, Object> localsMapOrNull() {
        if (locals == null) {
            return null;
        } else {
            return PyMapping.map(locals);
        }
    }

    /**
     * Execute the code in this frame, pushing it to the stack of the
     * current {@link ThreadState} and popping it afterwards.
     *
     * @return return value of the frame
     */
    // Compare CPython PyEval_EvalFrameEx in ceval.c
    abstract Object eval();

    @Override
    public Object call(Object[] args, String[] names) throws ArgumentError, Throwable {
        // Fill the local variables that are arguments
        ArgParser.FrameWrapper wrapper = getWrapper();
        func.getArgParser().parseToFrame(wrapper, args, names);
        // Run the frame
        return eval();
    }

    @Override
    public PyBaseException typeError(ArgumentError ae, Object[] args, String[] names) {
        // We can use the default message format, adding only the name.
        return FastCall.typeError(getCode().name, ae, args, names);
    }

    /**
     * Create (or update) a dictionary representation of the values of the
     * local variables (including the values of cell variables) to be held
     * in {@link PyFrame#locals}. Each type of {@code frame} is free to use
     * its own internal representation of its local variables, but each must
     * provide this method to set {@link #locals} from them.
     */
    // Compare CPython PyFrame_FastToLocalsWithError in frameobject.c
    // Also PyFrame_FastToLocals in frameobject.c
    abstract void fastToLocals();
}
