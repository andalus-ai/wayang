package tech.kayys.wayang.integration.ir;
import static org.junit.jupiter.api.Assertions.*;
import java.util.*; import org.junit.jupiter.api.Test;
class IntegrationDefinitionValidatorTest {
 private final IntegrationDefinitionValidator validator=new IntegrationDefinitionValidator(new StaticComponentCatalog(Set.of("http","kafka"),Set.of("validate","filter","to","wayang.content-based-router","wayang.send")));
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

 @Test void validatesTypedConditionReferencesAndExplicitDefault() {
  var expression=new ConditionExpression("priority",ConditionExpressionKind.HEADER_EQUALS,"x-order-type","priority");
  var nodes=List.of(new RouteNode("router","wayang.content-based-router",Map.of(),null),
   new RouteNode("priority-send","wayang.send",Map.of(),"out"),new RouteNode("fallback-send","wayang.send",Map.of(),"out"));
  var edges=List.of(new RouteEdge("router","priority-send",null,"priority",false),
   new RouteEdge("router","fallback-send",null,null,true));
  var route=new RouteDefinition("r","in","router",nodes,edges,new ErrorPolicy(new RetryPolicy(1,0,0,1,false),null,true));
  var valid=new IntegrationDefinition(3,"orders","3",List.of(
   new EndpointDefinition("in","kafka",EndpointRole.CONSUMER,Map.of(),Map.of()),
   new EndpointDefinition("out","kafka",EndpointRole.PRODUCER,Map.of(),Map.of())),
   List.of(route),List.of(expression));
  assertTrue(validator.validate(valid).valid());
  var unresolved=new RouteDefinition("r","in","router",nodes,
   List.of(new RouteEdge("router","priority-send",null,"missing",false),edges.get(1)),
   new ErrorPolicy(new RetryPolicy(1,0,0,1,false),null,true));
  var invalid=new IntegrationDefinition(3,"orders","3",valid.endpoints(),List.of(unresolved),List.of(expression));
  assertTrue(validator.validate(invalid).errors().stream().anyMatch(x->x.code().equals("WIR_CONDITION_EXPRESSION_UNKNOWN")));
 }
 @Test void rejectsTypedBranchesWithoutExactlyOneDefault() {
  var nodes=List.of(new RouteNode("router","filter",Map.of(),null),new RouteNode("a","to",Map.of(),"out"));
  var route=new RouteDefinition("r","in","router",nodes,
   List.of(new RouteEdge("router","a",null,"missing",false)),
   new ErrorPolicy(new RetryPolicy(1,0,0,1,false),null,true));
  var definition=new IntegrationDefinition(3,"orders","3",List.of(
   new EndpointDefinition("in","kafka",EndpointRole.CONSUMER,Map.of(),Map.of()),
   new EndpointDefinition("out","kafka",EndpointRole.PRODUCER,Map.of(),Map.of())),List.of(route),List.of());
  assertTrue(validator.validate(definition).errors().stream().anyMatch(x->x.code().equals("WIR_CONDITION_DEFAULT_COUNT")));
 }

 @Test void validatesTypedKafkaProducerAndConsumerSettingsInSchemaV4() {
  var consumer=new KafkaEndpointConfiguration("cluster-prod","orders.created","orders-workers",KafkaOffsetReset.EARLIEST,
   KafkaPayloadEncoding.UTF8,KafkaPayloadEncoding.BASE64,100,30000,1048576);
  var producer=new KafkaEndpointConfiguration("cluster-prod","orders.normalized",null,null,
   KafkaPayloadEncoding.UTF8,KafkaPayloadEncoding.UTF8,100,30000,1048576);
  var endpoints=List.of(
   new EndpointDefinition("in","kafka",EndpointRole.CONSUMER,Map.of(),Map.of(),null,consumer),
   new EndpointDefinition("out","kafka",EndpointRole.PRODUCER,Map.of(),Map.of(),null,producer));
  var route=new RouteDefinition("r","in","send",List.of(new RouteNode("send","wayang.send",Map.of(),"out")),
   List.of(),new ErrorPolicy(new RetryPolicy(1,0,0,1,false),null,true));
  assertTrue(validator.validate(new IntegrationDefinition(4,"orders","4",endpoints,List.of(route),List.of())).valid());
 }
 @Test void rejectsKafkaWithoutTypedConfigurationOrWithGenericProperties() {
  var missing=new EndpointDefinition("out","kafka",EndpointRole.PRODUCER,Map.of(),Map.of());
  var generic=new EndpointDefinition("out","kafka",EndpointRole.PRODUCER,Map.of("bootstrap.servers","broker:9092"),Map.of(),
   null,new KafkaEndpointConfiguration("cluster","orders",null,null,KafkaPayloadEncoding.UTF8,KafkaPayloadEncoding.UTF8,10,30000,1024));
  var missingResult=validator.validate(new IntegrationDefinition(4,"orders","4",List.of(missing),List.of(),List.of()));
  var genericResult=validator.validate(new IntegrationDefinition(4,"orders","4",List.of(generic),List.of(),List.of()));
  assertTrue(missingResult.errors().stream().anyMatch(x->x.code().equals("WIR_KAFKA_CONFIGURATION_REQUIRED")));
  assertTrue(genericResult.errors().stream().anyMatch(x->x.code().equals("WIR_KAFKA_GENERIC_PROPERTIES")));
 }
 @Test void rejectsKafkaConfigurationOutsideSchemaV4AndForBidirectionalEndpoints() {
  var config=new KafkaEndpointConfiguration("cluster","orders",null,null,KafkaPayloadEncoding.UTF8,
   KafkaPayloadEncoding.UTF8,10,30000,1024);
  var old=new EndpointDefinition("out","kafka",EndpointRole.PRODUCER,Map.of(),Map.of(),null,config);
  var invalidRole=new EndpointDefinition("both","kafka",EndpointRole.BIDIRECTIONAL,Map.of(),Map.of(),null,config);
  var oldResult=validator.validate(new IntegrationDefinition(3,"orders","3",List.of(old),List.of(),List.of()));
  var roleResult=validator.validate(new IntegrationDefinition(4,"orders","4",List.of(invalidRole),List.of(),List.of()));
  assertTrue(oldResult.errors().stream().anyMatch(x->x.code().equals("WIR_KAFKA_SCHEMA_VERSION")));
  assertTrue(roleResult.errors().stream().anyMatch(x->x.code().equals("WIR_KAFKA_CONFIGURATION_INVALID")));
 }
 private static IntegrationDefinition definition(List<RouteNode> n,List<RouteEdge> e) { return new IntegrationDefinition(1,"orders","1",List.of(new EndpointDefinition("in","kafka",EndpointRole.CONSUMER,Map.of(),Map.of()),new EndpointDefinition("out","kafka",EndpointRole.PRODUCER,Map.of(),Map.of())),List.of(new RouteDefinition("r","in",n.getFirst().nodeId(),n,e,new ErrorPolicy(new RetryPolicy(3,100,1000,2,true),null,true)))); }

 @Test void requiresSchemaV8ForJsonStringBodyPredicates() {
  var expression=new ConditionExpression("reference",ConditionExpressionKind.BODY_JSON_PATH_STRING_CONTAINS,
   null,"$.order.reference","\"ORD\"");
  var schemaV7=new IntegrationDefinition(7,"orders","7",List.of(),List.of(),List.of(expression));
  var schemaV8=new IntegrationDefinition(8,"orders","8",List.of(),List.of(),List.of(expression));
  assertTrue(validator.validate(schemaV7).errors().stream()
   .anyMatch(x->x.code().equals("WIR_JSON_STRING_CONDITION_SCHEMA_VERSION")));
  assertFalse(validator.validate(schemaV8).errors().stream()
   .anyMatch(x->x.code().equals("WIR_JSON_STRING_CONDITION_SCHEMA_VERSION")));
 }

}
