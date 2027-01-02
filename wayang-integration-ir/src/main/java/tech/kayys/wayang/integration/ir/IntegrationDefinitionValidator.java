package tech.kayys.wayang.integration.ir;
import java.util.*;
/** Validates graph integrity and runtime capability allowlists without engine dependencies. */
public final class IntegrationDefinitionValidator {
 private final ComponentCatalog catalog;
 public IntegrationDefinitionValidator(ComponentCatalog catalog) { this.catalog=Objects.requireNonNull(catalog,"catalog"); }
 public ValidationResult validate(IntegrationDefinition definition) {
  Objects.requireNonNull(definition,"definition"); List<ValidationIssue> errors=new ArrayList<>(); Map<String,EndpointDefinition> endpoints=new HashMap<>();
  for(int i=0;i<definition.endpoints().size();i++) {
   EndpointDefinition e=definition.endpoints().get(i); String p="endpoints["+i+"]";
   if(endpoints.putIfAbsent(e.endpointId(),e)!=null) add(errors,"WIR_DUPLICATE_ENDPOINT",p,"Duplicate endpoint id: "+e.endpointId());
   if(!catalog.supportsEndpoint(e.componentId())) add(errors,"WIR_ENDPOINT_NOT_ALLOWED",p+".componentId","Endpoint component is not allowlisted: "+e.componentId());
   int typedCount = (e.httpConfiguration()!=null?1:0) + (e.kafkaConfiguration()!=null?1:0)
           + (e.jmsConfiguration()!=null?1:0) + (e.amqpConfiguration()!=null?1:0);
   if (typedCount > 1) add(errors,"WIR_ENDPOINT_TYPED_CONFIGURATION_CONFLICT",p,
           "An endpoint may declare exactly one typed transport configuration");
   if (definition.schemaVersion() < 5 && (e.jmsConfiguration()!=null || e.amqpConfiguration()!=null)) {
    add(errors,"WIR_MESSAGING_SCHEMA_VERSION",p,"Typed JMS and AMQP configurations require Integration IR schema v5");
   }
   if ("jms".equals(e.componentId())) {
    if (definition.schemaVersion() < 5) add(errors,"WIR_JMS_SCHEMA_VERSION",p,"JMS endpoints require Integration IR schema v5");
    if (e.jmsConfiguration()==null) add(errors,"WIR_JMS_CONFIGURATION_REQUIRED",p+".jmsConfiguration","JMS endpoint requires typed JMS configuration");
    else try { e.jmsConfiguration().validateForRole(e.role()); }
    catch (IllegalArgumentException invalid) { add(errors,"WIR_JMS_CONFIGURATION_INVALID",p+".jmsConfiguration",invalid.getMessage()); }
    if (!e.properties().isEmpty()) add(errors,"WIR_JMS_GENERIC_PROPERTIES",p+".properties","JMS endpoint does not accept generic properties");
    if (!e.secretReferences().isEmpty()) add(errors,"WIR_JMS_SECRET_MAPPING_UNSUPPORTED",p+".secretReferences","JMS credentials must be resolved through administrator-owned broker policy");
   } else if (e.jmsConfiguration()!=null) {
    add(errors,"WIR_JMS_CONFIGURATION_COMPONENT",p+".jmsConfiguration","Typed JMS configuration is valid only for componentId jms");
   }
   if ("amqp".equals(e.componentId())) {
    if (definition.schemaVersion() < 5) add(errors,"WIR_AMQP_SCHEMA_VERSION",p,"AMQP endpoints require Integration IR schema v5");
    if (e.amqpConfiguration()==null) add(errors,"WIR_AMQP_CONFIGURATION_REQUIRED",p+".amqpConfiguration","AMQP endpoint requires typed AMQP configuration");
    else try { e.amqpConfiguration().validateForRole(e.role()); }
    catch (IllegalArgumentException invalid) { add(errors,"WIR_AMQP_CONFIGURATION_INVALID",p+".amqpConfiguration",invalid.getMessage()); }
    if (!e.properties().isEmpty()) add(errors,"WIR_AMQP_GENERIC_PROPERTIES",p+".properties","AMQP endpoint does not accept generic properties");
    if (!e.secretReferences().isEmpty()) add(errors,"WIR_AMQP_SECRET_MAPPING_UNSUPPORTED",p+".secretReferences","AMQP credentials must be resolved through administrator-owned broker policy");
   } else if (e.amqpConfiguration()!=null) {
    add(errors,"WIR_AMQP_CONFIGURATION_COMPONENT",p+".amqpConfiguration","Typed AMQP configuration is valid only for componentId amqp");
   }
   if (definition.schemaVersion() >= 4) {
    if ("kafka".equals(e.componentId())) {
     if (e.kafkaConfiguration()==null) add(errors,"WIR_KAFKA_CONFIGURATION_REQUIRED",p+".kafkaConfiguration","Kafka endpoint requires typed Kafka configuration");
     else {
      try { e.kafkaConfiguration().validateForRole(e.role()); }
      catch (IllegalArgumentException invalid) { add(errors,"WIR_KAFKA_CONFIGURATION_INVALID",p+".kafkaConfiguration",invalid.getMessage()); }
     }
     if (!e.properties().isEmpty()) add(errors,"WIR_KAFKA_GENERIC_PROPERTIES",p+".properties","Kafka endpoint does not accept generic string properties");
     if (!e.secretReferences().isEmpty()) add(errors,"WIR_KAFKA_SECRET_MAPPING_UNSUPPORTED",p+".secretReferences","Kafka credentials must be resolved through the administrator-owned cluster policy");
     if (e.httpConfiguration()!=null) add(errors,"WIR_KAFKA_HTTP_CONFIGURATION",p+".httpConfiguration","Kafka endpoint cannot define HTTP configuration");
    } else if (e.kafkaConfiguration()!=null) {
     add(errors,"WIR_KAFKA_CONFIGURATION_COMPONENT",p+".kafkaConfiguration","Typed Kafka configuration is valid only for componentId kafka");
    }
   } else if (e.kafkaConfiguration()!=null) {
    add(errors,"WIR_KAFKA_SCHEMA_VERSION",p+".kafkaConfiguration","Typed Kafka configuration requires Integration IR schema v4");
   }
   if (definition.schemaVersion() >= 5) {
    if ("file".equals(e.componentId())) {
     if (e.fileConfiguration()==null) add(errors,"WIR_FILE_CONFIGURATION_REQUIRED",p+".fileConfiguration","File endpoint requires typed file configuration");
     if (e.databaseConfiguration()!=null || e.httpConfiguration()!=null || e.kafkaConfiguration()!=null)
      add(errors,"WIR_FILE_CONFIGURATION_CONFLICT",p,"File endpoint cannot combine protocol configurations");
     if (!e.properties().isEmpty() || !e.secretReferences().isEmpty())
      add(errors,"WIR_FILE_GENERIC_OPTIONS",p,"File options and credentials must be runtime-policy-owned");
     if (e.fileConfiguration()!=null) {
      boolean roleValid = e.fileConfiguration().operation()==FileEndpointConfiguration.Operation.READ
          ? e.role()==EndpointRole.CONSUMER : e.role()==EndpointRole.PRODUCER;
      if (!roleValid) add(errors,"WIR_FILE_ROLE_OPERATION",p+".role","READ requires CONSUMER and WRITE requires PRODUCER");
     }
    } else if (e.fileConfiguration()!=null) {
     add(errors,"WIR_FILE_CONFIGURATION_COMPONENT",p+".fileConfiguration","File configuration is valid only for componentId file");
    }
    if ("database".equals(e.componentId())) {
     if (e.databaseConfiguration()==null) add(errors,"WIR_DATABASE_CONFIGURATION_REQUIRED",p+".databaseConfiguration","Database endpoint requires typed database configuration");
     if (e.fileConfiguration()!=null || e.httpConfiguration()!=null || e.kafkaConfiguration()!=null)
      add(errors,"WIR_DATABASE_CONFIGURATION_CONFLICT",p,"Database endpoint cannot combine protocol configurations");
     if (!e.properties().isEmpty() || !e.secretReferences().isEmpty())
      add(errors,"WIR_DATABASE_GENERIC_OPTIONS",p,"Database options and credentials must be runtime-policy-owned");
     if (e.databaseConfiguration()!=null) {
      boolean roleValid = e.databaseConfiguration().operation()==DatabaseEndpointConfiguration.Operation.SELECT
          ? e.role()==EndpointRole.CONSUMER : e.role()==EndpointRole.PRODUCER;
      if (!roleValid) add(errors,"WIR_DATABASE_ROLE_OPERATION",p+".role","SELECT requires CONSUMER and EXECUTE requires PRODUCER");
     }
    } else if (e.databaseConfiguration()!=null) {
     add(errors,"WIR_DATABASE_CONFIGURATION_COMPONENT",p+".databaseConfiguration","Database configuration is valid only for componentId database");
    }
   } else if (e.fileConfiguration()!=null || e.databaseConfiguration()!=null) {
    add(errors,"WIR_FILE_DATABASE_SCHEMA_VERSION",p,"File and database endpoint contracts require Integration IR schema v5");
   }
   if ("http".equals(e.componentId())) {
    if (definition.schemaVersion() < 2) add(errors,"WIR_HTTP_SCHEMA_VERSION",p,"HTTP endpoint configuration requires Integration IR schema v2");
    if (e.httpConfiguration()==null) add(errors,"WIR_HTTP_CONFIGURATION_REQUIRED",p+".httpConfiguration","HTTP endpoint requires typed HTTP configuration");
    if (e.role()!=EndpointRole.PRODUCER) add(errors,"WIR_HTTP_PRODUCER_ONLY",p+".role","The initial HTTP connector contract supports producer endpoints only");
    if (!e.properties().isEmpty()) add(errors,"WIR_HTTP_GENERIC_PROPERTIES",p+".properties","HTTP endpoint does not accept generic string properties");
    if (!e.secretReferences().isEmpty()) add(errors,"WIR_HTTP_SECRET_MAPPING_UNSUPPORTED",p+".secretReferences","HTTP authentication secret mapping is not part of this contract version");
   } else if (e.httpConfiguration()!=null) {
    add(errors,"WIR_HTTP_CONFIGURATION_COMPONENT",p+".httpConfiguration","Typed HTTP configuration is valid only for componentId http");
   }
  }
  Set<String> expressionIds=new HashSet<>();
  for (int i=0;i<definition.conditionExpressions().size();i++) {
   ConditionExpression expression=definition.conditionExpressions().get(i);
   if (!expressionIds.add(expression.expressionId())) add(errors,"WIR_DUPLICATE_CONDITION_EXPRESSION", "conditionExpressions["+i+"]", "Duplicate condition expression id: "+expression.expressionId());
   if (expression.kind().isBodyJsonPredicate() && definition.schemaVersion() < 6) {
    add(errors,"WIR_JSON_BODY_CONDITION_SCHEMA_VERSION","conditionExpressions["+i+"]",
        "JSON body predicates require Integration IR schema v6");
   }
   if (expression.kind().isBodyJsonNumericPredicate() && definition.schemaVersion() < 7) {
    add(errors,"WIR_JSON_NUMERIC_CONDITION_SCHEMA_VERSION","conditionExpressions["+i+"]",
        "Numeric JSON body predicates require Integration IR schema v7");
   }
   if (expression.kind().isBodyJsonStringPredicate() && definition.schemaVersion() < 8) {
    add(errors,"WIR_JSON_STRING_CONDITION_SCHEMA_VERSION","conditionExpressions["+i+"]",
        "JSON string body predicates require Integration IR schema v8");
   }
  }
  Set<String> routeIds=new HashSet<>();
  for(int i=0;i<definition.routes().size();i++) { RouteDefinition r=definition.routes().get(i); String p="routes["+i+"]"; if(!routeIds.add(r.routeId())) add(errors,"WIR_DUPLICATE_ROUTE",p,"Duplicate route id: "+r.routeId());
   EndpointDefinition source=endpoints.get(r.sourceEndpointId()); if(source==null) add(errors,"WIR_SOURCE_ENDPOINT_UNKNOWN",p+".sourceEndpointId","Unknown source endpoint: "+r.sourceEndpointId()); else if(source.role()==EndpointRole.PRODUCER) add(errors,"WIR_SOURCE_ENDPOINT_ROLE",p+".sourceEndpointId","Producer-only endpoint cannot be a route source");
   if(r.errorPolicy().deadLetterEndpointId()!=null) { EndpointDefinition dlq=endpoints.get(r.errorPolicy().deadLetterEndpointId()); if(dlq==null) add(errors,"WIR_DLQ_ENDPOINT_UNKNOWN",p+".errorPolicy.deadLetterEndpointId","Unknown dead-letter endpoint"); else if(dlq.role()==EndpointRole.CONSUMER) add(errors,"WIR_DLQ_ENDPOINT_ROLE",p+".errorPolicy.deadLetterEndpointId","Consumer-only endpoint cannot be a dead-letter destination"); }
   validateGraph(r,endpoints,p,definition.schemaVersion(),expressionIds,errors);
   CbrContractValidator.validate(r,definition,expressionIds,p,errors);
  }
  return new ValidationResult(errors,List.of());
 }
 private void validateGraph(RouteDefinition r,Map<String,EndpointDefinition> endpoints,String p,int schemaVersion,Set<String> expressionIds,List<ValidationIssue> errors) {
  Map<String,RouteNode> nodes=new HashMap<>();
  for(int i=0;i<r.nodes().size();i++) { RouteNode n=r.nodes().get(i); String np=p+".nodes["+i+"]"; if(nodes.putIfAbsent(n.nodeId(),n)!=null) add(errors,"WIR_DUPLICATE_NODE",np,"Duplicate node id: "+n.nodeId()); if(!catalog.supportsPattern(n.patternId())) add(errors,"WIR_PATTERN_NOT_ALLOWED",np+".patternId","Pattern is not allowlisted: "+n.patternId());
   if(n.targetEndpointId()!=null) { EndpointDefinition target=endpoints.get(n.targetEndpointId()); if(target==null) add(errors,"WIR_TARGET_ENDPOINT_UNKNOWN",np+".targetEndpointId","Unknown target endpoint: "+n.targetEndpointId()); else if(target.role()==EndpointRole.CONSUMER) add(errors,"WIR_TARGET_ENDPOINT_ROLE",np+".targetEndpointId","Consumer-only endpoint cannot be a destination"); }
  }
  if(!nodes.containsKey(r.startNodeId())) add(errors,"WIR_START_NODE_UNKNOWN",p+".startNodeId","Unknown start node: "+r.startNodeId());
  Map<String,List<String>> graph=new HashMap<>();
  Map<String,List<RouteEdge>> typedBranches=new HashMap<>();
  for(int i=0;i<r.edges().size();i++) {
   RouteEdge e=r.edges().get(i); String ep=p+".edges["+i+"]";
   boolean from=nodes.containsKey(e.fromNodeId()),to=nodes.containsKey(e.toNodeId());
   if(!from) add(errors,"WIR_EDGE_SOURCE_UNKNOWN",ep+".fromNodeId","Unknown edge source");
   if(!to) add(errors,"WIR_EDGE_TARGET_UNKNOWN",ep+".toNodeId","Unknown edge target");
   if(from&&to) graph.computeIfAbsent(e.fromNodeId(),x->new ArrayList<>()).add(e.toNodeId());
   if (schemaVersion >= 3) {
    if (e.condition()!=null) add(errors,"WIR_LEGACY_CONDITION_V3",ep+".condition","Schema v3 must use typed expression references, not legacy condition strings");
    if (e.conditionExpressionId()!=null || e.defaultBranch()) {
     typedBranches.computeIfAbsent(e.fromNodeId(),x->new ArrayList<>()).add(e);
     if (e.conditionExpressionId()!=null && !expressionIds.contains(e.conditionExpressionId())) add(errors,"WIR_CONDITION_EXPRESSION_UNKNOWN",ep+".conditionExpressionId","Unknown condition expression id");
     if ((e.conditionExpressionId()==null)==(!e.defaultBranch())) add(errors,"WIR_CONDITION_BRANCH_INVALID",ep,"Branch must be exactly one of expression reference or explicit default");
    }
   } else if (e.conditionExpressionId()!=null || e.defaultBranch()) {
    add(errors,"WIR_CONDITION_SCHEMA_VERSION",ep,"Typed condition branches require schema v3");
   }
  }
  for (Map.Entry<String,List<RouteEdge>> entry:typedBranches.entrySet()) {
   long defaults=entry.getValue().stream().filter(RouteEdge::defaultBranch).count();
   if (entry.getValue().size()<2) add(errors,"WIR_CONDITION_BRANCH_COUNT",p+".edges","A conditional branch set requires at least two outgoing edges");
   if (defaults!=1) add(errors,"WIR_CONDITION_DEFAULT_COUNT",p+".edges","A conditional branch set requires exactly one default edge");
  }
  if(nodes.containsKey(r.startNodeId())) { Set<String> seen=new HashSet<>(); ArrayDeque<String> q=new ArrayDeque<>(); q.add(r.startNodeId()); while(!q.isEmpty()) { String n=q.removeFirst(); if(seen.add(n)) q.addAll(graph.getOrDefault(n,List.of())); } for(String id:nodes.keySet()) if(!seen.contains(id)) add(errors,"WIR_UNREACHABLE_NODE",p+".nodes","Node unreachable from route start: "+id); }
 }
 private static void add(List<ValidationIssue> e,String c,String p,String m) { e.add(new ValidationIssue(c,p,m)); }
}
