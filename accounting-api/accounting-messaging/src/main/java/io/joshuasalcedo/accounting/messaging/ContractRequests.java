package io.joshuasalcedo.accounting.messaging;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.Header;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.MessageListener;
import org.springframework.kafka.support.KafkaHeaders;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * The server side over Kafka: each message on the requests topic is a contract call, run by a {@link
 * ContractDispatcher}.
 * <ul>
 *   <li>A call that asks for a reply (a {@code kafka_replyTopic} header, as {@code ReplyingKafkaTemplate} and {@link
 *       KafkaTransport} send) gets one on that topic, with its correlation id.</li>
 *   <li>A call that asks for none (one way: another system handing in bills, say) is only run. A refusal (400, 404,
 *       409) is logged and the call skipped; a failure (500, e.g. the database down) is thrown, so the container's
 *       error handler retries it.</li>
 * </ul>
 * The message key keeps one thing's calls in order: {@link KafkaTransport} keys a call by its first id.
 */
public final class ContractRequests implements MessageListener<String, String> {

    private static final Logger LOG = System.getLogger(ContractRequests.class.getName());

    private final ContractDispatcher dispatcher;
    private final KafkaTemplate<String, String> replies;

    public ContractRequests(ContractDispatcher dispatcher, KafkaTemplate<String, String> replies) {
        this.dispatcher = Objects.requireNonNull(dispatcher, "dispatcher");
        this.replies = Objects.requireNonNull(replies, "replies");
    }

    @Override
    public void onMessage(ConsumerRecord<String, String> request) {
        ContractDispatcher.Reply reply = dispatcher.handle(request.value());
        Header replyTopic = request.headers().lastHeader(KafkaHeaders.REPLY_TOPIC);
        if (replyTopic == null) {
            if (reply.refused() && reply.problem().status() >= 500) {
                throw new IllegalStateException("A one-way accounting call failed: " + reply.problem().detail());
            }
            if (reply.refused()) {
                LOG.log(Level.WARNING, "A one-way accounting call was refused at {0}-{1}@{2}: {3} {4}", request.topic(),
                        request.partition(), request.offset(), reply.problem().title(), reply.problem().detail());
            }
            return;
        }
        Header partition = request.headers().lastHeader(KafkaHeaders.REPLY_PARTITION);
        ProducerRecord<String, String> out = new ProducerRecord<>(new String(replyTopic.value(), StandardCharsets.UTF_8),
                partition == null ? null : ByteBuffer.wrap(partition.value()).getInt(), request.key(), dispatcher.write(reply));
        Header correlation = request.headers().lastHeader(KafkaHeaders.CORRELATION_ID);
        if (correlation != null) {
            out.headers().add(KafkaHeaders.CORRELATION_ID, correlation.value());
        }
        replies.send(out);
    }
}
