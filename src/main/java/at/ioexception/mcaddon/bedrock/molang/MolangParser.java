package at.ioexception.mcaddon.bedrock.molang;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * Turns a Molang source string into an expression tree.
 *
 * Molang is the small expression language Bedrock uses wherever a value has to be computed at
 * render time. This covers the subset the add-on actually uses: arithmetic, comparisons, the
 * ternary and null coalescing operators, `Math.*` functions, `q.*` queries, `v.*` and `t.*`
 * variables and the structs they hold, `this`, and statement lists ending in `return`.
 */
public final class MolangParser {
    /**
     * The most passes a loop runs. The Bedrock client applies no cap in its loop instructions, so this
     * is a guard against a pack hanging the game inside one expression, set far past any count a
     * pack writes.
     */
    private static final int LOOP_LIMIT = 65536;

    /**
     * A divisor known as the expression loads becomes a multiplication by its inverse, and by zero
     * where it is smaller than this (read from the Bedrock client). A divisor worked out as the
     * expression runs divides as floats do, so it may give an infinity or NaN that flows on.
     */
    private static final double SMALLEST_DIVISOR = 1.1920929e-7;

    /**
     * Thrown where the parser meets something it cannot read.
     *
     * Bedrock answers zero for a malformed expression as a whole, so reading the part in front of
     * the mistake and calling that the answer would be worse than nothing. Every site that cannot go
     * on says so the same way, and `parse` turns all of them into the one answer.
     */
    private static final class Malformed extends RuntimeException {
        private static final long serialVersionUID = 1L;

        Malformed() {
            super(null, null, false, false);
        }
    }

    /**
     * A `return` inside a brace block, which ends the whole expression with its value. Packs pick a
     * texture with `v.a ? {return Texture.a;}; return Texture.b;`, and a return that ended only its
     * block would always answer `Texture.b`.
     */
    private static final class Returned extends RuntimeException {
        private static final long serialVersionUID = 1L;

        private final transient MolangValue value;

        Returned(MolangValue value) {
            super(null, null, false, false);
            this.value = value;
        }
    }

    /**
     * A `break` or a `continue`, which ends the pass of the innermost loop running it. Neither is
     * parsed outside a loop, so one never escapes the expression.
     */
    private static final class Jump extends RuntimeException {
        private static final long serialVersionUID = 1L;
        private static final Jump BREAK = new Jump();
        private static final Jump CONTINUE = new Jump();

        private Jump() {
            super(null, null, false, false);
        }
    }

    /**
     * A `v.` or `t.` variable read while it holds no value, which ends the whole evaluation with
     * zero (read from the Bedrock client). Statements before the read keep what they did, `??` takes
     * its right side instead, and a read through `->` answers zero and goes on.
     */
    private static final class Missing extends RuntimeException {
        private static final long serialVersionUID = 1L;

        private final String name;

        Missing(String name) {
            super(null, null, false, false);
            this.name = name;
        }
    }

    /** Hears each variable an evaluation stopped at, which Bedrock logs as a content error. */
    private static volatile Consumer<String> missingVariables = name -> { };

    private final String source;
    private int at;

    /** How many loops the parser is inside, which is where `break` and `continue` may stand. */
    private int loops;

    private MolangParser(String source) {
        this.source = source;
        this.at = 0;
    }

    public static void reportMissingVariablesTo(Consumer<String> listener) {
        missingVariables = listener;
    }

    /** Parses a whole Molang value, which may be a plain expression or a list of statements. */
    public static MolangExpression parse(String source) {
        MolangExpression parsed = tryParse(source);
        return parsed == null ? MolangExpression.ZERO : parsed;
    }

    /** The same, or null where the source is blank or does not parse. */
    public static MolangExpression tryParse(String source) {
        if (source == null || source.isBlank()) return null;

        try {
            return new MolangParser(source).parseProgram();
        } catch (Malformed ignored) {
            return null;
        }
    }

    /**
     * An expression as a pack writes it in JSON: a number, a boolean, a Molang string, or the object
     * form `{"expression": "...", "version": n}` Mojang's schemas allow wherever an expression may
     * stand. Anything else answers 0.
     */
    public static MolangExpression parse(JsonElement json) {
        if (json == null || json.isJsonNull()) return MolangExpression.ZERO;
        if (json.isJsonObject()) {
            JsonElement expression = json.getAsJsonObject().get("expression");
            return expression != null && expression.isJsonPrimitive()
                ? parse(expression.getAsString()) : MolangExpression.ZERO;
        }
        if (!json.isJsonPrimitive()) return MolangExpression.ZERO;

        JsonPrimitive value = json.getAsJsonPrimitive();
        if (value.isNumber()) return MolangExpression.constant(value.getAsDouble());
        if (value.isBoolean()) return MolangExpression.constant(value.getAsBoolean() ? 1 : 0);
        return parse(value.getAsString());
    }

    private MolangExpression parseProgram() {
        List<MolangExpression> statements = new ArrayList<>();
        boolean returns = false;
        boolean closed = false;

        while (true) {
            skipSpace();
            if (at >= source.length()) break;

            if (word("return")) {
                MolangExpression value = parseExpression();
                statements.add(value);
                returns = true;
                skipSpace();
                if (peek() == ';') at += 1;
                break;
            }

            statements.add(parseExpression());
            skipSpace();
            if (peek() != ';') break;
            at += 1;
            closed = true;
        }

        skipSpace();
        if (at < source.length() || statements.isEmpty()) throw new Malformed();
        // A statement closed by `;` makes a complex expression, which answers 0 without a `return`.
        MolangExpression whole = statements.get(0);
        if (closed && !returns && statements.size() == 1) {
            MolangExpression only = whole;
            whole = environment -> {
                only.evaluate(environment);
                return MolangValue.ZERO;
            };
        } else if (statements.size() > 1) {
            List<MolangExpression> program = List.copyOf(statements);
            int last = program.size() - 1;
            boolean valueIsLast = returns;
            whole = environment -> {
                MolangValue result = MolangValue.ZERO;
                for (int i = 0; i < program.size(); i++) {
                    MolangValue value = program.get(i).evaluate(environment);
                    if (i == last && valueIsLast) result = value;
                }
                return result;
            };
        }
        MolangExpression body = whole;
        return environment -> {
            try {
                return body.evaluate(environment);
            } catch (Returned returned) {
                return returned.value;
            } catch (Missing missing) {
                missingVariables.accept(missing.name);
                return MolangValue.ZERO;
            }
        };
    }

    private MolangExpression parseExpression() {
        return parseTernary();
    }

    private MolangExpression parseBlock() {
        List<MolangExpression> statements = new ArrayList<>();
        while (true) {
            skipSpace();
            if (at >= source.length() || peek() == '}') break;

            boolean returns = word("return");
            MolangExpression statement = parseExpression();
            if (returns) {
                statements.add(environment -> {
                    throw new Returned(statement.evaluate(environment));
                });
            } else {
                statements.add(statement);
            }
            skipSpace();
            if (peek() == ';') at += 1;
            if (returns) break;
        }

        List<MolangExpression> block = List.copyOf(statements);
        return environment -> {
            MolangValue result = MolangValue.ZERO;
            for (MolangExpression statement : block) result = statement.evaluate(environment);
            return result;
        };
    }

    private MolangExpression parseTernary() {
        MolangExpression condition = parseNullCoalesce();
        skipSpace();
        if (peek() != '?' || peekAt(1) == '?') return condition;

        at += 1;
        MolangExpression whenTrue = parseExpression();
        skipSpace();

        // `a ? b` with no colon is legal Molang and yields zero when false.
        if (peek() != ':') {
            return environment -> condition.evaluate(environment).truthy()
                ? whenTrue.evaluate(environment)
                : MolangValue.ZERO;
        }
        at += 1;
        MolangExpression whenFalse = parseExpression();
        return environment -> condition.evaluate(environment).truthy()
            ? whenTrue.evaluate(environment)
            : whenFalse.evaluate(environment);
    }

    private MolangExpression parseNullCoalesce() {
        MolangExpression left = parseOr();
        skipSpace();
        if (peek() != '?' || peekAt(1) != '?') return left;

        at += 2;
        MolangExpression right = parseNullCoalesce();
        return environment -> {
            MolangValue value;
            try {
                value = left instanceof MolangExpression.Maybe maybe && !maybe.isPresent(environment)
                    ? null : left.evaluate(environment);
            } catch (Missing missing) {
                value = null;
            }
            return value != null ? value : right.evaluate(environment);
        };
    }

    private MolangExpression parseOr() {
        MolangExpression left = parseAnd();
        while (true) {
            skipSpace();
            if (peek() != '|' || peekAt(1) != '|') return left;
            at += 2;
            MolangExpression right = parseAnd();
            MolangExpression current = left;
            left = environment -> MolangValue.of(
                current.evaluate(environment).truthy() || right.evaluate(environment).truthy());
        }
    }

    private MolangExpression parseAnd() {
        MolangExpression left = parseEquality();
        while (true) {
            skipSpace();
            if (peek() != '&' || peekAt(1) != '&') return left;
            at += 2;
            MolangExpression right = parseEquality();
            MolangExpression current = left;
            left = environment -> MolangValue.of(
                current.evaluate(environment).truthy() && right.evaluate(environment).truthy());
        }
    }

    private MolangExpression parseEquality() {
        MolangExpression left = parseRelational();
        while (true) {
            skipSpace();
            boolean equals = peek() == '=' && peekAt(1) == '=';
            boolean differs = peek() == '!' && peekAt(1) == '=';
            if (!equals && !differs) return left;

            at += 2;
            MolangExpression right = parseRelational();
            MolangExpression current = left;
            left = environment -> MolangValue.of(
                current.evaluate(environment).matches(right.evaluate(environment)) == equals);
        }
    }

    private MolangExpression parseRelational() {
        MolangExpression left = parseAdditive();
        while (true) {
            skipSpace();
            char operator = peek();
            if (operator != '<' && operator != '>') return left;
            boolean orEqual = peekAt(1) == '=';

            at += orEqual ? 2 : 1;
            MolangExpression right = parseAdditive();
            MolangExpression current = left;
            boolean lessThan = operator == '<';
            left = environment -> {
                double a = current.evaluate(environment).number();
                double b = right.evaluate(environment).number();
                boolean result = lessThan ? (orEqual ? a <= b : a < b) : (orEqual ? a >= b : a > b);
                return MolangValue.of(result);
            };
        }
    }

    private MolangExpression parseAdditive() {
        MolangExpression left = parseMultiplicative();
        while (true) {
            skipSpace();
            char operator = peek();
            if (operator != '+' && operator != '-') return left;

            at += 1;
            MolangExpression right = parseMultiplicative();
            left = operator == '+' ? arithmetic(left, right, Double::sum) : arithmetic(left, right, (a, b) -> a - b);
        }
    }

    private MolangExpression parseMultiplicative() {
        MolangExpression left = parseUnary();
        while (true) {
            skipSpace();
            char operator = peek();
            if (operator != '*' && operator != '/') return left;

            at += 1;
            MolangExpression right = parseUnary();
            if (operator == '*') {
                left = arithmetic(left, right, (a, b) -> a * b);
            } else if (right instanceof MolangExpression.Constant divisor) {
                double b = divisor.value().number();
                left = arithmetic(left, MolangExpression.constant(Math.abs(b) >= SMALLEST_DIVISOR ? 1 / b : 0),
                    (a, factor) -> a * factor);
            } else {
                left = arithmetic(left, right, (a, b) -> a / b);
            }
        }
    }

    /**
     * Two numbers combined, folded into a constant where both are known as the expression loads.
     *
     * Bedrock folds the same way, which is what lets a division by a known divisor become a
     * multiplication by its inverse.
     */
    private static MolangExpression arithmetic(MolangExpression left, MolangExpression right,
        java.util.function.DoubleBinaryOperator operator) {
        if (left instanceof MolangExpression.Constant a && right instanceof MolangExpression.Constant b) {
            return MolangExpression.constant(operator.applyAsDouble(a.value().number(), b.value().number()));
        }
        return environment -> MolangValue.of(operator.applyAsDouble(
            left.evaluate(environment).number(), right.evaluate(environment).number()));
    }

    private MolangExpression parseUnary() {
        skipSpace();
        if (peek() == '-') {
            at += 1;
            MolangExpression operand = parseUnary();
            if (operand instanceof MolangExpression.Constant constant) {
                return MolangExpression.constant(-constant.value().number());
            }
            return environment -> MolangValue.of(-operand.evaluate(environment).number());
        }
        if (peek() == '!' && peekAt(1) != '=') {
            at += 1;
            MolangExpression operand = parseUnary();
            return environment -> MolangValue.of(!operand.evaluate(environment).truthy());
        }
        return parsePrimary();
    }

    private MolangExpression parsePrimary() {
        skipSpace();
        char start = peek();

        if (start == '(') {
            at += 1;
            MolangExpression inner = parseExpression();
            skipSpace();
            if (peek() == ')') at += 1;
            return inner;
        }
        // A brace block groups statements where one expression is expected, as a ternary branch does.
        if (start == '{') {
            at += 1;
            MolangExpression block = parseBlock();
            skipSpace();
            if (peek() == '}') at += 1;
            return block;
        }
        if (start == '\'' || start == '"') return parseString(start);
        if (Character.isDigit(start) || start == '.') return parseNumber();
        if (Character.isLetter(start) || start == '_') return parsePath();

        throw new Malformed();
    }

    private MolangExpression parseString(char quote) {
        at += 1;
        int start = at;
        while (at < source.length() && source.charAt(at) != quote) at += 1;
        MolangValue value = MolangValue.of(source.substring(start, at));
        if (at < source.length()) at += 1;
        return environment -> value;
    }

    private MolangExpression parseNumber() {
        int start = at;
        while (at < source.length() && (Character.isDigit(source.charAt(at)) || source.charAt(at) == '.')) at += 1;
        String text = source.substring(start, at);
        try {
            return MolangExpression.constant(Double.parseDouble(text));
        } catch (NumberFormatException ignored) {
            throw new Malformed();
        }
    }

    /** Handles `this`, `Math.f(...)`, `q.name(...)`, `v.name`, `t.name`, and assignment to a variable. */
    private MolangExpression parsePath() {
        String head = readName().toLowerCase(Locale.ROOT);

        if (head.equals("this")) return MolangEnvironment::self;
        if (head.equals("true")) return MolangExpression.constant(1);
        if (head.equals("false")) return MolangExpression.constant(0);

        if (head.equals("loop")) return parseLoop();
        if (head.equals("for_each")) return parseForEach();
        if (head.equals("break") || head.equals("continue")) {
            if (loops == 0) throw new Malformed();
            Jump jump = head.equals("break") ? Jump.BREAK : Jump.CONTINUE;
            return environment -> {
                throw jump;
            };
        }

        skipSpace();
        if (peek() != '.') throw new Malformed();
        at += 1;
        // A variable or a query can hold a struct, so the name may carry members after it.
        StringBuilder path = new StringBuilder(readName());
        List<String> members = new ArrayList<>();
        while (peek() == '.' && (Character.isLetter(peekAt(1)) || peekAt(1) == '_')) {
            at += 1;
            String member = readName();
            path.append('.').append(member);
            members.add(member.toLowerCase(Locale.ROOT).intern());
        }
        String name = path.toString();
        // Interned, so the maps and switches a name is looked up in every frame find it by identity.
        String insensitive = name.toLowerCase(Locale.ROOT).intern();
        String root = (members.isEmpty() ? insensitive : insensitive.substring(0, insensitive.indexOf('.'))).intern();

        return arrow(switch (head) {
            case "math" -> parseCall(arguments -> MolangMath.call(insensitive, arguments));
            case "query", "q" -> {
                List<MolangExpression> arguments = readArguments();
                // A query taking arguments names the member it wants after the call.
                members.addAll(trailingMembers());
                List<String> member = List.copyOf(members);
                yield environment -> environment.query(root, evaluateAll(arguments, environment)).member(member);
            }
            case "context", "c" -> parseContext(root, List.copyOf(members));
            case "variable", "v" -> parseVariable(new Variable(false, root, List.copyOf(members)));
            case "temp", "t" -> parseVariable(new Variable(true, root, List.copyOf(members)));
            // A render controller names its textures, geometries and materials rather than computing them.
            case "texture", "geometry", "material" -> {
                MolangValue key = MolangValue.of(name);
                yield environment -> key;
            }
            case "array" -> parseArrayIndex(name);
            default -> throw new Malformed();
        });
    }

    /**
     * `left->right` evaluates `right` as the entity `left` refers to, so `v.friend->v.location` reads
     * the friend's variable and `t.pig->q.is_baby` asks the pig.
     *
     * A left side that refers to no entity, or to one that is gone, answers zero without evaluating
     * the right side.
     */
    private MolangExpression arrow(MolangExpression left) {
        skipSpace();
        if (peek() != '-' || peekAt(1) != '>') return left;

        at += 2;
        skipSpace();
        MolangExpression right = parsePrimary();
        return environment -> {
            MolangEnvironment scope = left.evaluate(environment).scope();
            if (scope == null) return MolangValue.ZERO;
            try {
                return right.evaluate(scope);
            } catch (Missing missing) {
                return MolangValue.ZERO;
            }
        };
    }

    /** `c.name`, which `??` falls through on where it holds an entity that is gone. */
    private MolangExpression parseContext(String name, List<String> members) {
        List<MolangExpression> arguments = readArguments();
        List<String> member = new ArrayList<>(members);
        member.addAll(trailingMembers());
        List<String> path = List.copyOf(member);
        return new MolangExpression.Maybe() {
            @Override
            public MolangValue evaluate(MolangEnvironment environment) {
                return environment.context(name, evaluateAll(arguments, environment)).member(path);
            }

            @Override
            public boolean isPresent(MolangEnvironment environment) {
                return evaluate(environment).resolves();
            }
        };
    }

    /**
     * `loop(count, {statements})` evaluates its count once and runs its block while what is left of
     * the count is above zero, so 2.5 runs three passes and NaN none (read from the Bedrock client).
     * The body has to be a brace block.
     */
    private MolangExpression parseLoop() {
        skipSpace();
        if (peek() != '(') throw new Malformed();
        at += 1;
        MolangExpression count = parseExpression();
        skipSpace();
        if (peek() != ',') throw new Malformed();
        at += 1;
        skipSpace();
        if (peek() != '{') throw new Malformed();
        loops += 1;
        MolangExpression body = parseExpression();
        loops -= 1;
        skipSpace();
        if (peek() != ')') throw new Malformed();
        at += 1;

        return environment -> {
            double passes = Math.ceil(count.evaluate(environment).number());
            int times = passes > 0 ? (int) Math.min(passes, LOOP_LIMIT) : 0;
            for (int i = 0; i < times; i++) {
                if (!pass(body, environment)) break;
            }
            return MolangValue.ZERO;
        };
    }

    /** Runs one pass of a loop's body, answering false once a `break` has ended the loop. */
    private static boolean pass(MolangExpression body, MolangEnvironment environment) {
        try {
            body.evaluate(environment);
            return true;
        } catch (Jump jump) {
            return jump == Jump.CONTINUE;
        }
    }

    /**
     * `for_each(t.name, array, {statements})` runs its block once per entity the array holds, with
     * the variable holding that entity.
     */
    private MolangExpression parseForEach() {
        skipSpace();
        if (peek() != '(') throw new Malformed();
        at += 1;
        Variable each = readVariable();
        MolangExpression array = nextArgument();
        loops += 1;
        MolangExpression body = nextArgument();
        loops -= 1;
        skipSpace();
        if (peek() != ')') throw new Malformed();
        at += 1;

        return environment -> {
            for (MolangValue.Reference entity : array.evaluate(environment).references().toList()) {
                each.assign(environment, MolangValue.of(entity));
                if (!pass(body, environment)) break;
            }
            return MolangValue.ZERO;
        };
    }

    private MolangExpression nextArgument() {
        skipSpace();
        if (peek() != ',') throw new Malformed();
        at += 1;
        return parseExpression();
    }

    /** The `v.name` or `t.name` a statement assigns to, members included. */
    private Variable readVariable() {
        skipSpace();
        String head = readName().toLowerCase(Locale.ROOT);
        boolean temporary = head.equals("temp") || head.equals("t");
        if (!temporary && !head.equals("variable") && !head.equals("v")) throw new Malformed();
        if (peek() != '.') throw new Malformed();
        at += 1;
        String name = readName().toLowerCase(Locale.ROOT);
        return new Variable(temporary, name, trailingMembers());
    }

    /** A `v.` or `t.` variable, and the path of members into the struct it holds. */
    private record Variable(boolean temporary, String name, List<String> members) {
        MolangValue read(MolangEnvironment environment) {
            MolangValue held = held(environment);
            if (held == null) throw new Missing((temporary ? "t." : "v.") + name);
            return members.isEmpty() ? held : held.member(members);
        }

        boolean isSet(MolangEnvironment environment) {
            MolangValue held = held(environment);
            return held != null && held.hasMember(members);
        }

        void assign(MolangEnvironment environment, MolangValue value) {
            MolangValue stored = members.isEmpty() ? value
                : (temporary ? environment.temporary(name) : environment.variable(name)).with(members, value);
            if (temporary) environment.setTemporary(name, stored);
            else environment.setVariable(name, stored);
        }

        private MolangValue held(MolangEnvironment environment) {
            return temporary ? environment.heldTemporary(name) : environment.heldVariable(name);
        }
    }

    private MolangExpression parseVariable(Variable variable) {
        skipSpace();
        // An assignment is a statement in its own right and evaluates to the value it stored.
        if (peek() == '=' && peekAt(1) != '=') {
            at += 1;
            MolangExpression value = parseExpression();
            return environment -> {
                MolangValue result = value.evaluate(environment);
                variable.assign(environment, result);
                return result;
            };
        }
        return new MolangExpression.Maybe() {
            @Override
            public MolangValue evaluate(MolangEnvironment environment) {
                return variable.read(environment);
            }

            @Override
            public boolean isPresent(MolangEnvironment environment) {
                return variable.isSet(environment) && variable.read(environment).resolves();
            }
        };
    }

    private MolangExpression parseArrayIndex(String name) {
        skipSpace();
        if (peek() != '[') return environment -> environment.element(name, 0);

        at += 1;
        MolangExpression index = parseExpression();
        skipSpace();
        if (peek() == ']') at += 1;
        return environment -> environment.element(name, (int) index.evaluate(environment).number());
    }

    private MolangExpression parseCall(java.util.function.Function<List<MolangValue>, MolangValue> function) {
        List<MolangExpression> arguments = readArguments();
        return environment -> function.apply(evaluateAll(arguments, environment));
    }

    /** The `.x` chain trailing a call, which names one member of the struct the call answered with. */
    private List<String> trailingMembers() {
        List<String> members = new ArrayList<>();
        while (peek() == '.' && (Character.isLetter(peekAt(1)) || peekAt(1) == '_')) {
            at += 1;
            members.add(readName().toLowerCase(Locale.ROOT));
        }
        return members;
    }

    private List<MolangExpression> readArguments() {
        skipSpace();
        if (peek() != '(') return List.of();

        at += 1;
        List<MolangExpression> arguments = new ArrayList<>();
        skipSpace();
        if (peek() == ')') {
            at += 1;
            return arguments;
        }
        while (true) {
            arguments.add(parseExpression());
            skipSpace();
            if (peek() == ',') {
                at += 1;
                continue;
            }
            if (peek() == ')') at += 1;
            break;
        }
        return List.copyOf(arguments);
    }

    private static List<MolangValue> evaluateAll(List<MolangExpression> arguments, MolangEnvironment environment) {
        List<MolangValue> values = new ArrayList<>(arguments.size());
        for (MolangExpression argument : arguments) values.add(argument.evaluate(environment));
        return values;
    }

    private String readName() {
        int start = at;
        while (at < source.length()) {
            char character = source.charAt(at);
            if (!Character.isLetterOrDigit(character) && character != '_') break;
            at += 1;
        }
        return source.substring(start, at);
    }

    private boolean word(String keyword) {
        skipSpace();
        if (!source.startsWith(keyword, at)) return false;
        int after = at + keyword.length();
        if (after < source.length()
            && (Character.isLetterOrDigit(source.charAt(after)) || source.charAt(after) == '_')) {
            return false;
        }
        at = after;
        return true;
    }

    private void skipSpace() {
        while (at < source.length() && Character.isWhitespace(source.charAt(at))) at += 1;
    }

    private char peek() {
        return at < source.length() ? source.charAt(at) : '\0';
    }

    private char peekAt(int offset) {
        int index = at + offset;
        return index < source.length() ? source.charAt(index) : '\0';
    }
}
