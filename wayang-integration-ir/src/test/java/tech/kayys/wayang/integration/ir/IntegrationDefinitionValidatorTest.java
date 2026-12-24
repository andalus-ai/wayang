package tech.kayys.wayang.integration.ir;
import static org.junit.jupiter.api.Assertions.*;
import java.util.*; import org.junit.jupiter.api.Test;
class IntegrationDefinitionValidatorTest {
 private final IntegrationDefinitionValidator validator=new IntegrationDefinitionValidator(new StaticComponentCatalog(Set.of("http","kafka"),Set.of("validate","filter","to")));
 @Test void acceptsValidGraphAndCycles() { var nodes=List.of(new RouteNode("a","validate",Map.of(),null),new RouteNode("b","to",Map.of(),"out")); var edges=List.of(new RouteEdge("a","b",null),new RouteEdge("b","a",null)); assertTrue(validator.validate(definition(nodes,edges)).valid()); }
 @Test void rejectsUnknownCapabilitiesAndReferences() { var d=new IntegrationDefinition(1,"orders","1",List.of(new EndpointDefinition("in","unsafe",EndpointRole.CONSUMER,Map.of(),Map.of())),List.of(new RouteDefinition("r","missing","x",List.of(new RouteNode("x","script",Map.of(),"missing")),List.of(),new ErrorPolicy(new RetryPolicy(2,10,100,2,true),null,true)))); var result=validator.validate(d); assertFalse(result.valid()); assertTrue(result.errors().stream().anyMatch(x->x.code().equals("WIR_ENDPOINT_NOT_ALLOWED"))); assertTrue(result.errors().stream().anyMatch(x->x.code().equals("WIR_SOURCE_ENDPOINT_UNKNOWN"))); assertTrue(result.errors().stream().anyMatch(x->x.code().equals("WIR_PATTERN_NOT_ALLOWED"))); }
 @Test void rejectsUnreachableNodes() { assertFalse(validator.validate(definition(List.of(new RouteNode("a","validate",Map.of(),null),new RouteNode("orphan","filter",Map.of(),null)),List.of())).valid()); }
 @Test void enforcesEndpointDirections() { var d=new IntegrationDefinition(1,"orders","1",List.of(new EndpointDefinition("src","http",EndpointRole.PRODUCER,Map.of(),Map.of()),new EndpointDefinition("dst","kafka",EndpointRole.CONSUMER,Map.of(),Map.of())),List.of(new RouteDefinition("r","src","a",List.of(new RouteNode("a","to",Map.of(),"dst")),List.of(),new ErrorPolicy(new RetryPolicy(1,0,0,1,false),null,true)))); var result=validator.validate(d); assertFalse(result.valid()); assertTrue(result.errors().stream().anyMatch(x->x.code().equals("WIR_SOURCE_ENDPOINT_ROLE"))); assertTrue(result.errors().stream().anyMatch(x->x.code().equals("WIR_TARGET_ENDPOINT_ROLE"))); }

 @Test void requiresTypedHttpProducerConfigurationInSchemaV2() {
  var endpoint=new EndpointDefinition("http-out","http",EndpointRole.PRODUCER,Map.of(),Map.of(),
   new HttpEndpointConfiguration("approved-orders",HttpMethod.POST,"v1/orders",1000,5000,1024,2048,HttpRedirectPolicy.DENY));
  var definition=new IntegrationDefinition(2,"orders","2",List.of(endpoint),List.of());
  assertTrue(validator.validate(definition).valid());
 }
 @Test void rejectsHttpWithoutTypedConfigurationAndRejectsHttpConsumer() {
  var missing=new EndpointDefinition("http-out","http",EndpointRole.PRODUCER,Map.of(),Map.of());
  var consumer=new EndpointDefinition("http-in","http",EndpointRole.CONSUMER,Map.of(),Map.of(),
   new HttpEndpointConfiguration("approved-orders",HttpMethod.GET,"v1/orders",1000,5000,1024,2048,HttpRedirectPolicy.DENY));
  var missingResult=validator.validate(new IntegrationDefinition(2,"orders","2",List.of(missing),List.of()));
  var consumerResult=validator.validate(new IntegrationDefinition(2,"orders","2",List.of(consumer),List.of()));
  assertTrue(missingResult.errors().stream().anyMatch(x->x.code().equals("WIR_HTTP_CONFIGURATION_REQUIRED")));
  assertTrue(consumerResult.errors().stream().anyMatch(x->x.code().equals("WIR_HTTP_PRODUCER_ONLY")));
 }
 @Test void rejectsTypedHttpConfigurationInSchemaV1() {
  var endpoint=new EndpointDefinition("http-out","http",EndpointRole.PRODUCER,Map.of(),Map.of(),
   new HttpEndpointConfiguration("approved-orders",HttpMethod.POST,"v1/orders",1000,5000,1024,2048,HttpRedirectPolicy.DENY));
  var result=validator.validate(new IntegrationDefinition(1,"orders","1",List.of(endpoint),List.of()));
  assertTrue(result.errors().stream().anyMatch(x->x.code().equals("WIR_HTTP_SCHEMA_VERSION")));
 }

 private static IntegrationDefinition definition(List<RouteNode> n,List<RouteEdge> e) { return new IntegrationDefinition(1,"orders","1",List.of(new EndpointDefinition("in","kafka",EndpointRole.CONSUMER,Map.of(),Map.of()),new EndpointDefinition("out","kafka",EndpointRole.PRODUCER,Map.of(),Map.of())),List.of(new RouteDefinition("r","in",n.getFirst().nodeId(),n,e,new ErrorPolicy(new RetryPolicy(3,100,1000,2,true),null,true)))); }
}
