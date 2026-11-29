package io.joshuasalcedo.accounting.messaging;

import io.joshuasalcedo.accounting.contract.AccountingClient;
import io.joshuasalcedo.accounting.contract.ContractException;
import io.joshuasalcedo.accounting.contract.Problem;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.requestreply.ReplyingKafkaTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.Arrays;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * The client side over Kafka: the contract's interfaces, each call sent to the requests topic. {@link #replying} waits
 * for the server's reply and returns its result (or throws {@link ContractException}); {@link #oneWay} only sends,
 * its methods returning null, for handing things in without waiting.
 *
 * <pre>{@code
 * AccountingClient accounting = AccountingClient.over(KafkaTransport.replying(template, "accounting.requests", json, Duration.ofSeconds(10)));
 * }</pre>
 * A call is keyed by its first id (a vendor's, a bill's, a chart's), so one thing's calls stay in order.
 */
public final class KafkaTransport implements AccountingClient.Transport {

    private final ReplyingKafkaTemplate<String, String, String> replying;
    private final KafkaTemplate<String, String> oneWay;
    private final String topic;
    private final JsonMapper json;
    private final Duration timeout;

    private KafkaTransport(ReplyingKafkaTemplate<String, String, String> replying, KafkaTemplate<String, String> oneWay,
                           String topic, JsonMapper json, Duration timeout) {
        this.replying = replying;
        this.oneWay = oneWay;
        this.topic = Objects.requireNonNull(topic, "topic");
        this.json = Objects.requireNonNull(json, "json");
        this.timeout = timeout;
    }

    /** Calls that wait up to {@code timeout} for the server's reply. */
    public static KafkaTransport replying(ReplyingKafkaTemplate<String, String, String> template, String topic, JsonMapper json,
                                          Duration timeout) {
        return new KafkaTransport(Objects.requireNonNull(template, "template"), null, topic, json,
                                  Objects.requireNonNull(timeout, "timeout"));
    }

    /** Calls that are only sent; what they return is null, a refusal is logged by the server. */
    public static KafkaTransport oneWay(KafkaTemplate<String, String> template, String topic, JsonMapper json) {
        return new KafkaTransport(null, Objects.requireNonNull(template, "template"), topic, json, null);
    }

    @Override
    public <T> T create(Class<T> api) {
        if (!AccountingClient.APIS.contains(api)) {
            throw new IllegalArgumentException(api + " is not an interface of the accounting contract");
        }
        InvocationHandler handler = (proxy, method, args) -> {
            if (method.getDeclaringClass() == Object.class) {
                return switch (method.getName()) {
                    case "toString" -> "KafkaTransport[" + api.getSimpleName() + " on " + topic + "]";
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> throw new UnsupportedOperationException(method.getName());
                };
            }
            return call(api, method, args == null ? new Object[0] : args);
        };
        return api.cast(Proxy.newProxyInstance(api.getClassLoader(), new Class<?>[]{api}, handler));
    }

    private Object call(Class<?> api, Method method, Object[] args) throws InterruptedException {
        String key = Arrays.stream(args).filter(UUID.class::isInstance).map(Object::toString).findFirst().orElse(null);
        ProducerRecord<String, String> record = new ProducerRecord<>(topic, key,
                ContractDispatcher.call(json, api, method.getName(), args));
        if (oneWay != null) {
            oneWay.send(record);
            return null;
        }
        ConsumerRecord<String, String> reply;
        try {
            reply = replying.sendAndReceive(record, timeout).get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (ExecutionException e) {
            throw new IllegalStateException("No reply to " + api.getSimpleName() + "." + method.getName(), e.getCause());
        } catch (TimeoutException e) {
            throw new IllegalStateException("No reply to " + api.getSimpleName() + "." + method.getName() + " in " + timeout, e);
        }
        JsonNode body = json.readTree(reply.value());
        if (body.has("problem")) {
            throw new ContractException(json.treeToValue(body.get("problem"), Problem.class));
        }
        if (method.getReturnType() == void.class) {
            return null;
        }
        return json.treeToValue(body.get("result"), json.getTypeFactory().constructType(method.getGenericReturnType()));
    }
}
