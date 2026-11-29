package io.joshuasalcedo.accounting.messaging;

import io.joshuasalcedo.accounting.contract.AccountingClient;
import io.joshuasalcedo.accounting.contract.Problem;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Runs contract calls that arrive as JSON, on the implementations of the contract's interfaces (the same ones that
 * serve HTTP). A call is {@code {"api": "BillApi", "method": "enterBill", "args": [...]}}, its arguments in the method's
 * order and shapes; its reply is {@code {"result": ...}} or {@code {"problem": {"status", "title", "detail"}}}.
 * <p>
 * Each interface's methods have names of their own (the contract has no overloads), so api and method name one.
 */
public final class ContractDispatcher {

    private record Target(Object implementation, Method method) {
    }

    /** What a call came to: its result, or why it was refused. */
    public record Reply(JsonNode result, Problem problem) {
        public boolean refused() {
            return problem != null;
        }
    }

    private final Map<String, Target> targets = new LinkedHashMap<>();
    private final JsonMapper json;
    private final Function<Throwable, Problem> problems;
    private final Validator validator;

    /**
     * @param implementations what implements the contract's interfaces (one each)
     * @param problems        what a refusal stands for, e.g. accounting-web's {@code AccountingProblems::of}
     * @param validator       checks arguments against the contract's constraints, as HTTP does; none when null
     */
    public ContractDispatcher(Collection<?> implementations, JsonMapper json, Function<Throwable, Problem> problems,
                              Validator validator) {
        this.json = Objects.requireNonNull(json, "json");
        this.problems = Objects.requireNonNull(problems, "problems");
        this.validator = validator;
        for (Object implementation : implementations) {
            for (Class<?> api : AccountingClient.APIS) {
                if (!api.isInstance(implementation)) {
                    continue;
                }
                for (Method method : api.getMethods()) {
                    if (Modifier.isStatic(method.getModifiers()) || method.isDefault()) {
                        continue;
                    }
                    String key = api.getSimpleName() + "." + method.getName();
                    if (targets.put(key, new Target(implementation, method)) != null) {
                        throw new IllegalStateException(key + " is implemented twice, or overloaded");
                    }
                }
            }
        }
    }

    /** The calls it can run, e.g. {@code BillApi.enterBill}. */
    public Set<String> calls() {
        return targets.keySet();
    }

    /** Runs a call given as JSON. Never throws for a refusal: the reply says it. */
    public Reply handle(String call) {
        JsonNode node;
        try {
            node = json.readTree(call);
        } catch (JacksonException e) {
            return refused(400, "Unreadable", "A call is JSON: " + e.getOriginalMessage());
        }
        String key = node.path("api").asString("") + "." + node.path("method").asString("");
        Target target = targets.get(key);
        if (target == null) {
            return refused(404, "No such call", key);
        }
        Method method = target.method();
        JsonNode args = node.path("args");
        Class<?>[] types = method.getParameterTypes();
        if (args.size() != types.length) {
            return refused(400, "Wrong arguments", key + " takes " + types.length + " arguments, not " + args.size());
        }
        Object[] values = new Object[types.length];
        try {
            for (int i = 0; i < types.length; i++) {
                values[i] = json.treeToValue(args.get(i), json.getTypeFactory().constructType(method.getGenericParameterTypes()[i]));
            }
        } catch (JacksonException e) {
            return refused(400, "Unreadable", key + ": " + e.getOriginalMessage());
        }
        if (validator != null) {
            Set<ConstraintViolation<Object>> violations = validator.forExecutables()
                    .validateParameters(target.implementation(), method, values);
            if (!violations.isEmpty()) {
                return refused(400, "Invalid request", violations.stream()
                        .map(v -> v.getPropertyPath() + " " + v.getMessage()).sorted().collect(Collectors.joining("; ")));
            }
        }
        try {
            Object result = method.invoke(target.implementation(), values);
            return new Reply(json.valueToTree(result), null);
        } catch (InvocationTargetException e) {
            return new Reply(null, problems.apply(e.getCause()));
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("Cannot call " + key, e);
        }
    }

    /** The reply as JSON. */
    public String write(Reply reply) {
        ObjectNode out = json.createObjectNode();
        if (reply.refused()) {
            out.set("problem", json.valueToTree(reply.problem()));
        } else {
            out.set("result", reply.result());
        }
        return json.writeValueAsString(out);
    }

    /** A call as JSON: for a client that sends calls itself. */
    public static String call(JsonMapper json, Class<?> api, String method, Object... args) {
        ObjectNode call = json.createObjectNode();
        call.put("api", api.getSimpleName());
        call.put("method", method);
        ArrayNode list = call.putArray("args");
        for (Object arg : args) {
            list.add(json.valueToTree(arg));
        }
        return json.writeValueAsString(call);
    }

    private static Reply refused(int status, String title, String detail) {
        return new Reply(null, new Problem(status, title, detail));
    }
}
