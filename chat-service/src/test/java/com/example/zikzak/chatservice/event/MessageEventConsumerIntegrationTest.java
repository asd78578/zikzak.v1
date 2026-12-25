package com.example.zikzak.chatservice.event;

import com.example.zikzak.chatservice.PostgresContainerTest;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.serializer.JsonDeserializer;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.boot.test.mock.mockito.SpyBean;



import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.nullable;



@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=true"
})
@EmbeddedKafka(
        kraft = true,
        partitions = 3,
        topics = {
                "message.events.v1",
                "message.events.v1.DLT"
        },
        bootstrapServersProperty = "spring.kafka.bootstrap-servers"
)
class MessageEventConsumerIntegrationTest
        extends PostgresContainerTest {

    private static final String TOPIC =
            "message.events.v1";

    private static final String DLT_TOPIC =
            "message.events.v1.DLT";

    @Autowired
    private KafkaTemplate<Object, Object> kafkaTemplate;

    @Autowired
    private EmbeddedKafkaBroker embeddedKafkaBroker;

    @MockBean
    private ChatMessageEventHandler eventHandler;

    @SpyBean
    private MessageEventDltConsumer dltConsumer;

    @Test
    void shouldConsumeAndDeserializeMessageEvent() throws Exception {

        MessageEvent event = new MessageEvent(
                UUID.fromString(
                        "f14a3cce-4df5-4322-a718-f2297de9513e"
                ),
                MessageEventType.MESSAGE_SENT,
                501L,
                77L,
                900L,
                "Kafka message",
                "SENT",
                java.time.OffsetDateTime.parse(
                        "2026-09-03T20:00:00Z"
                )
        );

        kafkaTemplate.send(
                TOPIC,
                "77",
                event
        ).get(10, TimeUnit.SECONDS);

        ArgumentCaptor<MessageEvent> eventCaptor =
                ArgumentCaptor.forClass(MessageEvent.class);

        verify(eventHandler, timeout(10_000))
                .handle(eventCaptor.capture());

        MessageEvent consumedEvent =
                eventCaptor.getValue();

        assertThat(consumedEvent.eventId())
                .isEqualTo(event.eventId());

        assertThat(consumedEvent.type())
                .isEqualTo(MessageEventType.MESSAGE_SENT);

        assertThat(consumedEvent.messageId())
                .isEqualTo(501L);

        assertThat(consumedEvent.chatId())
                .isEqualTo(77L);

        assertThat(consumedEvent.senderAccountId())
                .isEqualTo(900L);

        assertThat(consumedEvent.content())
                .isEqualTo("Kafka message");

        assertThat(consumedEvent.status())
                .isEqualTo("SENT");
    }

    @Test
    void shouldRetryAndSendMessageToDlt()
            throws Exception {

        doThrow(
                new IllegalStateException(
                        "Simulated handler failure"
                )
        )
                .when(eventHandler)
                .handle(any(MessageEvent.class));

        MessageEvent event = new MessageEvent(
                UUID.randomUUID(),
                MessageEventType.MESSAGE_SENT,
                502L,
                88L,
                901L,
                "Message that will fail",
                "SENT",
                java.time.OffsetDateTime.now()
        );

        Map<String, Object> consumerProps =
                KafkaTestUtils.consumerProps(
                        "dlt-test-consumer",
                        "true",
                        embeddedKafkaBroker
                );

        JsonDeserializer<MessageEvent> deserializer =
                new JsonDeserializer<>(
                        MessageEvent.class,
                        false
                );

        deserializer.addTrustedPackages(
                "com.example.zikzak.chatservice.event"
        );

        Consumer<String, MessageEvent> consumer =
                new DefaultKafkaConsumerFactory<>(
                        consumerProps,
                        new StringDeserializer(),
                        deserializer
                )
                        .createConsumer();

        try {

            embeddedKafkaBroker.consumeFromAnEmbeddedTopic(
                    consumer,
                    DLT_TOPIC
            );

            var sendResult = kafkaTemplate.send(
                    TOPIC,
                    "88",
                    event
            ).get(10, TimeUnit.SECONDS);

            int originalPartition =
                    sendResult.getRecordMetadata().partition();

            verify(
                    eventHandler,
                    timeout(10_000).times(3)
            )
                    .handle(any(MessageEvent.class));

            ConsumerRecord<String, MessageEvent> dltRecord =
                    KafkaTestUtils.getSingleRecord(
                            consumer,
                            DLT_TOPIC,
                            java.time.Duration.ofSeconds(10)
                    );

            assertThat(dltRecord)
                    .isNotNull();

            assertThat(dltRecord.key())
                    .isEqualTo("88");

            assertThat(dltRecord.value().eventId())
                    .isEqualTo(event.eventId());

            assertThat(dltRecord.partition())
                    .isEqualTo(originalPartition);

            System.out.println("===== DAY 46 DLT RESULT =====");

            System.out.println(
                    "Original Event ID: " + event.eventId()
            );

            System.out.println(
                    "DLT Event ID: " + dltRecord.value().eventId()
            );

            System.out.println(
                    "Original Partition: " + originalPartition
            );

            System.out.println(
                    "DLT Partition: " + dltRecord.partition()
            );

            System.out.println(
                    "DLT Key: " + dltRecord.key()
            );

            System.out.println(
                    "DLT Topic: " + dltRecord.topic()
            );

            assertThat(dltRecord.value().messageId())
                    .isEqualTo(502L);

            assertThat(dltRecord.value().chatId())
                    .isEqualTo(88L);

            assertThat(dltRecord.value().content())
                    .isEqualTo("Message that will fail");

            ArgumentCaptor<MessageEvent> dltEventCaptor =
                    ArgumentCaptor.forClass(MessageEvent.class);

            verify(
                    dltConsumer,
                    timeout(10_000)
            )
                    .consume(
                            dltEventCaptor.capture(),
                            anyString(),
                            anyInt(),
                            anyLong(),
                            nullable(String.class),
                            nullable(String.class),
                            nullable(byte[].class)
                    );

            MessageEvent dltEvent =
                    dltEventCaptor.getValue();

            assertThat(dltEvent.messageId())
                    .isEqualTo(502L);

            assertThat(dltEvent.chatId())
                    .isEqualTo(88L);

            assertThat(dltEvent.content())
                    .isEqualTo("Message that will fail");

        } finally {
            consumer.close();
        }
    }

    @Test
    void shouldRecoverAfterTemporaryFailure() throws Exception {

        UUID eventId = UUID.randomUUID();

        MessageEvent event = new MessageEvent(
                eventId,
                MessageEventType.MESSAGE_SENT,
                503L,
                99L,
                902L,
                "Temporary failure recovery",
                "SENT",
                java.time.OffsetDateTime.now()
        );

        java.util.List<Long> attempts =
                new java.util.concurrent.CopyOnWriteArrayList<>();

        org.mockito.Mockito.doAnswer(invocation -> {

            attempts.add(System.nanoTime());

            if (attempts.size() == 1) {
                throw new IllegalStateException(
                        "Simulated temporary failure"
                );
            }

            return MessageEventHandlingResult.PROCESSED;

        }).when(eventHandler).handle(
                org.mockito.ArgumentMatchers.argThat(
                        received -> received != null
                                && eventId.equals(received.eventId())
                )
        );

        kafkaTemplate.send(TOPIC, "99", event)
                .get(10, TimeUnit.SECONDS);

        verify(eventHandler, timeout(15_000).times(2))
                .handle(org.mockito.ArgumentMatchers.argThat(
                        received -> received != null
                                && eventId.equals(received.eventId())
                ));

        verify(dltConsumer, org.mockito.Mockito.after(3000).never())
                .consume(
                        org.mockito.ArgumentMatchers.argThat(
                                received -> received != null
                                        && eventId.equals(received.eventId())
                        ),
                        anyString(),
                        anyInt(),
                        anyLong(),
                        nullable(String.class),
                        nullable(String.class),
                        nullable(byte[].class)
                );

        assertThat(attempts).hasSize(2);

        long backoffMs = TimeUnit.NANOSECONDS.toMillis(
                attempts.get(1) - attempts.get(0)
        );

        System.out.println("===== DAY 46 RETRY RESULT =====");
        System.out.println("Event ID: " + eventId);
        System.out.println("Attempts: " + attempts.size());
        System.out.println("Backoff ms: " + backoffMs);
        System.out.println("DLT consumer calls: 0");

        assertThat(backoffMs).isGreaterThanOrEqualTo(900L);
    }

}