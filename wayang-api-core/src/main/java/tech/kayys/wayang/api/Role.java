package tech.kayys.wayang.api;

import tech.kayys.wayang.api.definition.Studio;

import java.util.EnumSet;
import java.util.Set;

/** Coarse roles of the Studio / Management console; each grants a set of {@link Permission}s. */
public enum Role {
    /** Read-only: browse definitions, runs, tasks and published knowledge schema metadata. */
    VIEWER(EnumSet.of(Permission.DEFINITION_READ, Permission.RUN_READ, Permission.KNOWLEDGE_SCHEMA_READ,
            Permission.INTEGRATION_READ)),
    /** Operate: start/cancel runs, complete tasks, send messages and inspect schema metadata. */
    OPERATOR(EnumSet.of(Permission.DEFINITION_READ, Permission.RUN_READ, Permission.RUN_START, Permission.RUN_CANCEL,
            Permission.TASK_COMPLETE, Permission.MESSAGE_SEND, Permission.KNOWLEDGE_SCHEMA_READ,
            Permission.INTEGRATION_READ)),
    /** Author definitions (and test-run them); schema governance remains a separately granted capability. */
    DESIGNER(EnumSet.of(Permission.DEFINITION_READ, Permission.DEFINITION_WRITE, Permission.RUN_READ, Permission.RUN_START,
            Permission.RUN_CANCEL, Permission.TASK_COMPLETE, Permission.MESSAGE_SEND, Permission.SECRET_LIST,
            Permission.KNOWLEDGE_SCHEMA_READ, Permission.INTEGRATION_READ)),
    /** Tenant administrator: all tenant-wide capabilities. */
    ADMIN(EnumSet.allOf(Permission.class));

    private final Set<Permission> permissions;

    Role(Set<Permission> permissions) {
        this.permissions = permissions;
    }

    public Set<Permission> permissions() {
        return permissions;
    }
}
