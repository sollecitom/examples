package sollecitom.examples.pulsar.messaging

import assertk.assertThat
import assertk.assertions.isEqualTo
import sollecitom.examples.pulsar.messaging.transaction.Transaction
import sollecitom.examples.pulsar.messaging.transaction.TransactionEvent
import sollecitom.examples.pulsar.messaging.transaction.andThenProcessed
import sollecitom.examples.pulsar.messaging.transaction.avro.avroSerde
import sollecitom.libs.swissknife.avro.serialization.utils.AvroSerde
import sollecitom.libs.swissknife.core.domain.text.Name
import sollecitom.libs.swissknife.core.test.utils.testProvider
import sollecitom.libs.swissknife.core.utils.Generators
import sollecitom.libs.swissknife.correlation.core.domain.context.InvocationContext
import sollecitom.libs.swissknife.correlation.core.test.utils.context.authenticated
import sollecitom.libs.swissknife.cryptography.domain.factory.CryptographicOperations
import sollecitom.libs.swissknife.cryptography.domain.key.generator.CryptographicKeyGenerator
import sollecitom.libs.swissknife.cryptography.domain.key.generator.newAesKey
import sollecitom.libs.swissknife.cryptography.domain.symmetric.encryption.aes.AES
import sollecitom.libs.swissknife.cryptography.implementation.bouncycastle.bouncyCastle
import sollecitom.libs.swissknife.ddd.test.utils.descendsFrom
import sollecitom.libs.swissknife.ddd.test.utils.isOriginating
import sollecitom.libs.swissknife.ddd.test.utils.originatesFrom
import sollecitom.libs.swissknife.configuration.domain.Environment
import sollecitom.libs.swissknife.logging.standard.configuration.configureLogging
import sollecitom.libs.swissknife.messaging.domain.message.consumer.MessageConsumer
import sollecitom.libs.swissknife.messaging.domain.message.consumer.messages
import sollecitom.libs.swissknife.messaging.domain.message.producer.MessageProducer
import sollecitom.libs.swissknife.messaging.domain.topic.Topic
import sollecitom.libs.swissknife.messaging.test.utils.message.MessagingTestSpecification
import sollecitom.libs.swissknife.messaging.test.utils.message.matches
import sollecitom.libs.swissknife.messaging.test.utils.message.outboundMessage
import sollecitom.libs.swissknife.messaging.test.utils.topic.create
import sollecitom.libs.swissknife.protected_value.domain.ProtectedValueFactory
import sollecitom.libs.swissknife.protected_value.implementation.bouncy_castle.aes256WithGCM
import sollecitom.libs.swissknife.core.domain.identity.InstanceInfo
import sollecitom.libs.swissknife.pulsar.avro.serialization.asPulsarSchema
import sollecitom.libs.swissknife.pulsar.test.utils.ensureTopicExists
import sollecitom.libs.swissknife.pulsar.messaging.adapter.newMessageConsumer
import sollecitom.libs.swissknife.pulsar.messaging.adapter.newMessageProducer
import sollecitom.libs.swissknife.pulsar.avro.utils.newMessageConsumer
import sollecitom.libs.swissknife.pulsar.test.utils.admin
import sollecitom.libs.swissknife.pulsar.test.utils.client
import sollecitom.libs.swissknife.pulsar.test.utils.newPulsarContainer
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.apache.pulsar.client.api.v5.schema.Schema
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS
import sollecitom.libs.swissknife.core.domain.identity.factory.invoke
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

@TestInstance(PER_CLASS)
class PulsarMessagingTests : MessagingTestSpecification, Generators by Generators.testProvider, CryptographicKeyGenerator {

    init {
        configureLogging(environment = Environment.EMPTY)
    }

    override val cryptographicOperations = CryptographicOperations.bouncyCastle(random = secureRandom)
    private val pulsar = newPulsarContainer()
    private val client = lazy { pulsar.client() }
    private val pulsarClient by client
    private val admin = lazy { pulsar.admin() }
    private val pulsarAdmin by admin
    override val timeout: Duration get() = 30.seconds
    private val key = newAesKey(variant = AES.Variant.AES_256)
    private val factory = ProtectedValueFactory.aes256WithGCM { key }

    @BeforeAll
    fun beforeAll() = pulsar.start()

    @AfterAll
    fun afterAll() {
        try {
            if (client.isInitialized()) pulsarClient.close()
        } finally {
            try {
                if (admin.isInitialized()) pulsarAdmin.close()
            } finally {
                pulsar.stop()
            }
        }
    }

    @Test
    suspend fun `a reopened subscription redelivers only the unacknowledged message`(): Unit = withTimeout(timeout) {
        val topic = newTopic()
        val subscription = newId().stringValue
        newMessageProducer(topic).use { producer ->
            producer.produce(outboundMessage(key = "key", value = "first"))
            producer.produce(outboundMessage(key = "key", value = "second"))
        }
        newMessageConsumer(setOf(topic), subscription).use { consumer ->
            consumer.receive().acknowledge()
            assertThat(consumer.receive().value).isEqualTo("second")
        }
        newMessageConsumer(setOf(topic), subscription).use { consumer ->
            val redelivery = consumer.receive()
            assertThat(redelivery.value).isEqualTo("second")
            redelivery.acknowledge()
        }
    }

    @Test
    suspend fun `sending and receiving a message in Avro`(): Unit = withTimeout(timeout) {

        val topic = newTopic()
        val clearTextCreditCardNumber = "1234 1234 5678 123498"
        val userId = newId.external()
        val protectedCreditCardNumber = factory.protectValue(clearTextCreditCardNumber, "credit card number".let(::Name), userId, String::toByteArray)
        val cardAuthWasRequested = cardAuthWasRequested(protectedCreditCardNumber)
        val cardAuthWasProcessed = cardAuthWasRequested.andThenProcessed()
        val tradeOrderWasRequested = tradeOrderWasRequested()
        val outboundMessages = listOf(
            outboundMessage(key = "a key", value = cardAuthWasRequested),
            outboundMessage(key = "a key", value = cardAuthWasProcessed),
            outboundMessage(key = "a key", value = tradeOrderWasRequested)
        )

        newMessageConsumer(serde = Transaction.avroSerde, topic = topic).use { consumer ->
            newMessageProducer(serde = Transaction.avroSerde, topic = topic).use { producer ->
                outboundMessages.forEach { producer.produce(message = it) }
                val receivedMessages = consumer.messages.take(3).toList()

                receivedMessages.forEachIndexed { index, receivedMessage -> assertThat(receivedMessage).matches(outboundMessages[index]) }
                receivedMessages.forEach { it.acknowledge() }
            }
        }
    }

    @Test
    suspend fun `sending and receiving events in Avro with a message converter`(): Unit = withTimeout(timeout) {

        val topic = newTopic()
        val clearTextCreditCardNumber = "1234 1234 5678 123498"
        val userId = newId.external()
        val protectedCreditCardNumber = factory.protectValue(clearTextCreditCardNumber, "credit card number".let(::Name), userId, String::toByteArray)
        val cardAuthWasRequested = cardAuthWasRequested(protectedCreditCardNumber)
        val cardAuthWasProcessed = cardAuthWasRequested.andThenProcessed()
        val tradeOrderWasRequested = tradeOrderWasRequested()
        val invocationContext = InvocationContext.authenticated()
        val event1 = cardAuthWasRequested.asEvent(invocationContext)
        val event2 = cardAuthWasProcessed.asEvent(invocationContext, parentEvent = event1.reference, originatingEvent = event1.reference)
        val event3 = tradeOrderWasRequested.asEvent(invocationContext)
        val outboundMessages = listOf(event1, event2, event3).map(TransactionEvent.messageConverter::toOutboundMessage)

        newMessageConsumer(serde = TransactionEvent.avroSerde, topic = topic).use { consumer ->
            newMessageProducer(serde = TransactionEvent.avroSerde, topic = topic).use { producer ->
                outboundMessages.forEach { producer.produce(message = it) }
                val receivedMessages = consumer.messages.take(3).toList()

                receivedMessages.forEachIndexed { index, receivedMessage -> assertThat(receivedMessage).matches(outboundMessages[index]) }
                assertThat(receivedMessages[1].value).descendsFrom(receivedMessages[0].value)
                assertThat(receivedMessages[1].value).originatesFrom(receivedMessages[0].value)
                assertThat(receivedMessages[2].value).isOriginating()
                receivedMessages.forEach { it.acknowledge() }
            }
        }
    }

    override fun newTopic(tenant: Name, namespaceName: Name, namespace: Topic.Namespace, name: Name, kind: Topic.Kind): Topic = Topic.of(kind, namespace, name).also { pulsarAdmin.ensureTopicExists(topic = it, isAllowAutoUpdateSchema = true) }

    // Producers take swissknife's defaults (no batching, no chunking, ZLIB); consumers start from the earliest message, by the same defaults, and receive only once started.
    override fun newMessageProducer(topic: Topic, name: String): MessageProducer<String> = pulsarClient.newMessageProducer(name.let(::Name), topic, Schema.string())

    override fun newMessageConsumer(topics: Set<Topic>, subscriptionName: String, name: String): MessageConsumer<String> = pulsarClient.newMessageConsumer(topics, consumerName = name.let(::Name), subscriptionName = subscriptionName.let(::Name), schema = Schema.string()).also { runBlocking { it.start() } }

    private fun <VALUE : Any> newMessageProducer(serde: AvroSerde<VALUE>, topic: Topic, name: String = newId().stringValue): MessageProducer<VALUE> = pulsarClient.newMessageProducer(name.let(::Name), topic, serde.asPulsarSchema())

    // Decodes each value with its writer's schema and resolves it to the serde's, so a value written by an older or newer schema version still reads.
    private fun <VALUE : Any> newMessageConsumer(serde: AvroSerde<VALUE>, topic: Topic, subscriptionName: String = newId().stringValue, name: String = newId().stringValue): MessageConsumer<VALUE> = pulsarClient.newMessageConsumer(serde = serde, topic = topic, instanceInfo = InstanceInfo(nodeName = name.let(::Name), groupName = subscriptionName.let(::Name))).also { runBlocking { it.start() } }
}