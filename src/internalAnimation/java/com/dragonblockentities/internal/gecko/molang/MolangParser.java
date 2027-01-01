package com.dragonblockentities.internal.gecko.molang;

import com.google.gson.JsonElement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Compile the scalar expressions used in DBE animation channels. Render-thread
 * queries are slots, not name lookups from inside the interpolation loop.
 * Literal expressions must remain distinct from already converted rotations
 * (ConstantValue), as the controller converts expression angles at evaluation.
 */
public final class MolangParser {
    private static final class Slot implements IValue {
        double value;
        public double get() { return value; }
    }
    private static final class Literal implements IValue {
        final double value;
        Literal(double value) { this.value = value; }
        public double get() { return value; }
    }

    private final Map<String, Slot> slots = new HashMap<>();
    private final Map<String, IValue> expressions = new HashMap<>();

    // Stock clips use only animation time and head rotation. Do not sample
    // rain, health, camera and world data until a pack actually asks for it.
    private boolean worldQueries;
    public boolean needsWorldQueries() { return worldQueries; }

    public void clear() {
        worldQueries = false;
        expressions.clear();
        slots.clear();
    }

    public void setValue(String name, double value) {
        slots.computeIfAbsent(name, k -> new Slot()).value = value;
    }

    public IValue parseJson(JsonElement value) {
        String source = value.getAsString().trim().toLowerCase(Locale.ROOT);
        return expressions.computeIfAbsent(source, text -> new Compiler(text).compile());
    }

    private static IValue folded(IValue operation, IValue... args) {
        for (IValue v : args) if (!(v instanceof Literal)) return operation;
        return new Literal(operation.get());
    }

    private final class Compiler {
        private final String text;
        private int pos;

        Compiler(String text) { this.text = text; }

        private MolangException error(String reason) {
            return new MolangException(reason + " at " + pos + " in " + text);
        }

        private void space() {
            while (pos < text.length() && Character.isWhitespace(text.charAt(pos))) pos++;
        }

        private boolean take(String token) {
            space();
            if (!text.startsWith(token, pos)) return false;
            pos += token.length();
            return true;
        }

        private void expect(String token) {
            if (!take(token)) throw error("Expected " + token);
        }

        private String identifier() {
            space();
            int start = pos;
            while (pos < text.length()) {
                char c = text.charAt(pos);
                if (c != '.' && c != '_' && !Character.isLetterOrDigit(c)) break;
                pos++;
            }
            return text.substring(start, pos);
        }

        private Slot variable(String id) {
            String key = id.startsWith("q.") ? "query." + id.substring(2) : id;
            if (key.startsWith("query.") && !key.equals("query.anim_time") && !key.equals("query.life_time")
                    && !key.equals("query.head_x_rotation") && !key.equals("query.head_y_rotation")) worldQueries = true;
            return slots.computeIfAbsent(key, k -> new Slot());
        }

        IValue compile() {
            if (text.isEmpty()) return new Literal(0);
            ArrayList<IValue> program = new ArrayList<>();
            do {
                space();
                if (pos == text.length()) break;
                int start = pos;
                String name = identifier();
                boolean returns = name.equals("return");
                if (!returns && !name.isEmpty() && take("=") && !text.startsWith("=", pos)) {
                    if (name.startsWith("q.") || name.startsWith("query.")) throw error("Read-only query");
                    Slot dest = variable(name);
                    IValue rhs = expression();
                    program.add(() -> dest.value = rhs.get());
                } else {
                    if (!returns) pos = start;
                    program.add(expression());
                    if (returns) { take(";"); break; }
                }
            } while (take(";"));
            space();
            if (pos != text.length() || program.isEmpty()) throw error("Unexpected token");
            if (program.size() == 1) return program.get(0);
            IValue[] lines = program.toArray(new IValue[0]);
            return () -> {
                double value = 0;
                for (IValue line : lines) value = line.get();
                return value;
            };
        }

        private IValue expression() {
            IValue condition = binary(0);
            if (!take("?")) return condition;
            IValue yes = expression();
            IValue no = take(":") ? expression() : new Literal(0);
            if (condition instanceof Literal) return condition.get() != 0 ? yes : no;
            return () -> condition.get() != 0 ? yes.get() : no.get();
        }

        private IValue binary(int level) {
            if (level == OPERATORS.length) return atom();
            IValue lhs = binary(level + 1);
            while (true) {
                String op = null;
                for (String candidate : OPERATORS[level]) {
                    if (take(candidate)) { op = candidate; break; }
                }
                if (op == null) return lhs;
                IValue rhs = binary(level + 1);
                lhs = folded(operation(op, lhs, rhs), lhs, rhs);
            }
        }

        private IValue atom() {
            if (take("-")) { IValue v = atom(); return folded(() -> -v.get(), v); }
            if (take("+")) return atom();
            if (take("!")) { IValue v = atom(); return folded(() -> v.get() == 0 ? 1 : 0, v); }
            if (take("(")) { IValue v = expression(); expect(")"); return v; }
            if (pos == text.length()) throw error("Missing operand");
            char first = text.charAt(pos);
            if (Character.isDigit(first) || first == '.') {
                int begin = pos;
                while (pos < text.length() && (Character.isDigit(text.charAt(pos)) || text.charAt(pos) == '.')) pos++;
                if (pos < text.length() && text.charAt(pos) == 'e') {
                    pos++;
                    if (pos < text.length() && (text.charAt(pos) == '-' || text.charAt(pos) == '+')) pos++;
                    while (pos < text.length() && Character.isDigit(text.charAt(pos))) pos++;
                }
                try { return new Literal(Double.parseDouble(text.substring(begin, pos))); }
                catch (NumberFormatException badNumber) { throw error("Invalid number"); }
            }
            String id = identifier();
            if (id.isEmpty()) throw error("Expected a value");
            if (id.equals("true")) return new Literal(1);
            if (id.equals("false")) return new Literal(0);
            if (id.equals("math.pi") || id.equals("pi")) return new Literal(Math.PI);
            if (!take("(")) return variable(id);
            ArrayList<IValue> args = new ArrayList<>(3);
            if (!take(")")) {
                do { args.add(expression()); } while (take(","));
                expect(")");
            }
            return function(id.startsWith("math.") ? id.substring(5) : id, args.toArray(new IValue[0]));
        }
    }

    private static final String[][] OPERATORS = {
            {"||"}, {"&&"}, {"==", "!="}, {"<=", ">=", "<", ">"}, {"+", "-"}, {"*", "/", "%"}, {"^"}
    };

    private static IValue operation(String op, IValue a, IValue b) {
        switch (op) {
            case "+": return () -> a.get() + b.get();
            case "-": return () -> a.get() - b.get();
            case "*": return () -> a.get() * b.get();
            case "/": return () -> { double x = a.get(), y = b.get(); return y == 0 ? x : x / y; };
            case "%": return () -> a.get() % b.get();
            case "^": return () -> Math.pow(a.get(), b.get());
            case ">": return () -> a.get() > b.get() ? 1 : 0;
            case "<": return () -> a.get() < b.get() ? 1 : 0;
            case ">=": return () -> a.get() >= b.get() ? 1 : 0;
            case "<=": return () -> a.get() <= b.get() ? 1 : 0;
            case "==": return () -> a.get() == b.get() ? 1 : 0;
            case "!=": return () -> a.get() != b.get() ? 1 : 0;
            case "&&": return () -> a.get() != 0 && b.get() != 0 ? 1 : 0;
            case "||": return () -> a.get() != 0 || b.get() != 0 ? 1 : 0;
            default: throw new MolangException("Unknown operator " + op);
        }
    }

    private static IValue function(String name, IValue[] args) {
        if (args.length == 1) {
            IValue a = args[0];
            switch (name) {
                case "sin": return folded(() -> Math.sin(Math.toRadians(a.get())), a);
                case "cos": return folded(() -> Math.cos(Math.toRadians(a.get())), a);
                case "asin": return folded(() -> Math.toDegrees(Math.asin(a.get())), a);
                case "acos": return folded(() -> Math.toDegrees(Math.acos(a.get())), a);
                case "atan": return folded(() -> Math.toDegrees(Math.atan(a.get())), a);
                case "abs": return folded(() -> Math.abs(a.get()), a);
                case "ceil": return folded(() -> Math.ceil(a.get()), a);
                case "floor": return folded(() -> Math.floor(a.get()), a);
                case "round": return folded(() -> Math.round(a.get()), a);
                case "trunc": return folded(() -> (long)a.get(), a);
                case "exp": return folded(() -> Math.exp(a.get()), a);
                case "ln": return folded(() -> Math.log(a.get()), a);
                case "sqrt": return folded(() -> Math.sqrt(a.get()), a);
                case "hermite_blend": return folded(() -> { double x = a.get(); return x*x*(3-2*x); }, a);
            }
        } else if (args.length == 2) {
            IValue a = args[0], b = args[1];
            switch (name) {
                case "atan2": return folded(() -> Math.toDegrees(Math.atan2(a.get(), b.get())), a, b);
                case "min": return folded(() -> Math.min(a.get(), b.get()), a, b);
                case "max": return folded(() -> Math.max(a.get(), b.get()), a, b);
                case "mod": return folded(() -> a.get() % b.get(), a, b);
                case "pow": return folded(() -> Math.pow(a.get(), b.get()), a, b);
                case "random": return () -> random(a.get(), b.get(), false);
                case "random_integer": return () -> random(a.get(), b.get(), true);
            }
        } else if (args.length == 3) {
            IValue a = args[0], b = args[1], c = args[2];
            switch (name) {
                case "clamp": return folded(() -> Math.min(Math.max(a.get(), b.get()), c.get()), a, b, c);
                case "lerp": return folded(() -> {
                    double x = a.get(); return x + (b.get()-x)*c.get();
                }, a, b, c);
                case "lerprotate": return folded(() -> {
                    double x = a.get(), angle = (b.get()-x) % 360;
                    if (angle >= 180) angle -= 360;
                    if (angle < -180) angle += 360;
                    return x + angle*c.get();
                }, a, b, c);
                case "die_roll":
                case "die_roll_integer":
                    boolean integer = name.endsWith("_integer");
                    return () -> {
                        int count = Math.min(1024, (int)a.get());
                        double total = 0, lo = b.get(), hi = c.get();
                        for (int i = 0; i < count; i++) total += random(lo, hi, integer);
                        return total;
                    };
            }
        }
        throw new MolangException("Unsupported function or arity " + name + "/" + args.length);
    }

    private static double random(double a, double b, boolean integer) {
        double low = Math.min(a,b), high = Math.max(a,b);
        double x = ThreadLocalRandom.current().nextDouble();
        return integer ? Math.floor(low + (high - low + 1)*x) : low + (high - low)*x;
    }
}
