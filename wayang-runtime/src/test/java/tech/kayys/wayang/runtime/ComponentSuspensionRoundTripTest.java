package tech.kayys.wayang.runtime;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.bpmn.ElementType;
import tech.kayys.wayang.bpmn.PlanNode;

class ComponentSuspensionRoundTripTest {

    private static final String COMPONENT_ID = "test.service";
    private static final String COMPONENT_VERSION = "1.0.0";

    @Test
    void preservesTimerAndMessageWaitMetadataAcrossCompatibilityAdapter() {
        Instant dueAt = Instant.parse("2027-01-02T12:00:00Z");
        DomainHandler delegate = new DomainHandler() {
            @Override
            public String executorType() {
                return "wayang-service";
            }

            @Override
            public NodeOutcome handle(String runId, PlanNode node, Map<String, Object> vars) {
                return new NodeOutcome.Waiting(new WaitTicket("resume-1", node.id(), "message",
                        Map.of("topic", "orders"), dueAt, "order.created", "order-42"));
            }
        };
        DomainHandlerExecutorAdapter adapter = new DomainHandlerExecutorAdapter(
                delegate, COMPONENT_ID, COMPONENT_VERSION);
        ComponentExecutorCatalog catalog = catalog(adapter);

        PlanNode node = componentNode();
        NodeOutcome outcome = new NodeRunner(List.of()).withComponentCatalog(catalog)
                .run("run-1", node, Map.of());

        assertInstanceOf(NodeOutcome.Waiting.class, outcome);
        WaitTicket ticket = ((NodeOutcome.Waiting) outcome).ticket();
        assertEquals("resume-1", ticket.token());
        assertEquals(node.id(), ticket.nodeId());
        assertEquals("message", ticket.kind());
        assertEquals(Map.of("topic", "orders"), ticket.info());
        assertEquals(dueAt, ticket.dueAt());
        assertEquals("order.created", ticket.messageName());
        assertEquals("order-42", ticket.correlationKey());
    }

    @Test
    void preservesLegacyWaitTicketWithoutOptionalSchedulingFields() {
        DomainHandler delegate = new DomainHandler() {
            @Override
            public String executorType() {
                return "wayang-service";
            }

            @Override
            public NodeOutcome handle(String runId, PlanNode node, Map<String, Object> vars) {
                return new NodeOutcome.Waiting(new WaitTicket("resume-2", node.id(), "human",
                        Map.of("assignee", "ops")));
            }
        };
        ComponentExecutorCatalog catalog = catalog(new DomainHandlerExecutorAdapter(
                delegate, COMPONENT_ID, COMPONENT_VERSION));

        NodeOutcome outcome = new NodeRunner(List.of()).withComponentCatalog(catalog)
                .run("run-2", componentNode(), Map.of());

        assertInstanceOf(NodeOutcome.Waiting.class, outcome);
        WaitTicket ticket = ((NodeOutcome.Waiting) outcome).ticket();
        assertEquals("resume-2", ticket.token());
        assertEquals("human", ticket.kind());
        assertEquals(Map.of("assignee", "ops"), ticket.info());
        assertNull(ticket.dueAt());
        assertNull(ticket.messageName());
        assertNull(ticket.correlationKey());
    }

    private static ComponentExecutorCatalog catalog(ComponentExecutor executor) {
        ComponentDescriptor descriptor = new ComponentDescriptor(
                COMPONENT_ID, COMPONENT_VERSION, ComponentDescriptor.Kind.NODE, "wayang-service",
                "Test service component", Set.of(Profile.Feature.SERVICE), List.of(),
                ComponentDescriptor.IsolationLevel.IN_PROCESS, Set.of());
        ComponentRegistry registry = new ComponentRegistry(List.of(descriptor), Profile.FULL);
        return ComponentExecutorCatalog.resolve(registry, List.of(COMPONENT_ID),
                List.of(new ComponentExecutorCatalog.ComponentExecutorBinding(
                        COMPONENT_ID, COMPONENT_VERSION, executor)));
    }

    private static PlanNode componentNode() {
        Map<String, Object> config = Map.of(
                ComponentIdentity.ID_KEY, COMPONENT_ID,
                ComponentIdentity.VERSION_KEY, COMPONENT_VERSION);
        return new PlanNode("service-1", "Service", ElementType.SERVICE_TASK, "wayang-service",
                config, List.of(), List.of());
    }
}
