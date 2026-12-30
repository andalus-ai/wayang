#define _GNU_SOURCE

#include <errno.h>
#include <fcntl.h>
#include <linux/openat2.h>
#include <linux/stat.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <sys/syscall.h>
#include <sys/types.h>
#include <unistd.h>

struct wayang_cgroup_session {
    int directory_fd;
    uint64_t mount_id;
};

static int fail_with_errno(int *error_out, int error_number) {
    if (error_out != NULL) {
        *error_out = error_number;
    }
    errno = error_number;
    return -1;
}

static int is_allowed_control(const char *name) {
    return name != NULL
            && (strcmp(name, "cpu.max") == 0
                || strcmp(name, "memory.max") == 0
                || strcmp(name, "pids.max") == 0);
}

/*
 * Opens the directory beneath a pinned root using openat2, then verifies the
 * mount ID from that exact descriptor. The descriptor remains owned by the
 * returned opaque session until wayang_cgroup_session_close.
 */
void *wayang_cgroup_session_open(
        const char *absolute_path,
        uint64_t expected_mount_id,
        int *error_out) {
    if (error_out != NULL) {
        *error_out = 0;
    }
    if (absolute_path == NULL || absolute_path[0] != '/'
            || absolute_path[1] == '\0' || expected_mount_id == 0) {
        fail_with_errno(error_out, EINVAL);
        return NULL;
    }

    int root_fd = open("/", O_PATH | O_DIRECTORY | O_CLOEXEC);
    if (root_fd < 0) {
        fail_with_errno(error_out, errno);
        return NULL;
    }

    struct open_how open_options = {
        .flags = O_PATH | O_DIRECTORY | O_CLOEXEC,
        .resolve = RESOLVE_IN_ROOT | RESOLVE_NO_SYMLINKS | RESOLVE_NO_MAGICLINKS
    };

    int directory_fd = (int) syscall(
            SYS_openat2,
            root_fd,
            absolute_path + 1,
            &open_options,
            sizeof(open_options));
    int open_error = errno;
    (void) close(root_fd);
    if (directory_fd < 0) {
        fail_with_errno(error_out, open_error);
        return NULL;
    }

    struct statx attributes;
    memset(&attributes, 0, sizeof(attributes));
    if (syscall(SYS_statx, directory_fd, "", AT_EMPTY_PATH, STATX_MNT_ID, &attributes) < 0) {
        int statx_error = errno;
        (void) close(directory_fd);
        fail_with_errno(error_out, statx_error);
        return NULL;
    }
    if ((attributes.stx_mask & STATX_MNT_ID) == 0) {
        (void) close(directory_fd);
        fail_with_errno(error_out, EOPNOTSUPP);
        return NULL;
    }
    if (attributes.stx_mnt_id != expected_mount_id) {
        (void) close(directory_fd);
        fail_with_errno(error_out, EXDEV);
        return NULL;
    }

    struct wayang_cgroup_session *session = calloc(1, sizeof(*session));
    if (session == NULL) {
        int allocation_error = errno == 0 ? ENOMEM : errno;
        (void) close(directory_fd);
        fail_with_errno(error_out, allocation_error);
        return NULL;
    }
    session->directory_fd = directory_fd;
    session->mount_id = attributes.stx_mnt_id;
    return session;
}

/*
 * Reads one allowlisted control file relative to the retained directory FD.
 * The caller supplies a bounded buffer; no path is reopened from Java.
 * Output memory is initialized before I/O so failures never expose stale
 * bytes or a stale byte count to the caller.
 */
int wayang_cgroup_session_read_control(
        void *opaque_session,
        const char *name,
        char *buffer,
        size_t capacity,
        size_t *bytes_read,
        int *error_out) {
    if (error_out != NULL) {
        *error_out = 0;
    }
    if (opaque_session == NULL || !is_allowed_control(name)
            || buffer == NULL || bytes_read == NULL
            || capacity == 0 || capacity > 4097) {
        return fail_with_errno(error_out, EINVAL);
    }

    *bytes_read = 0;
    memset(buffer, 0, capacity);

    struct wayang_cgroup_session *session = opaque_session;
    struct open_how open_options = {
        .flags = O_RDONLY | O_NONBLOCK | O_CLOEXEC,
        .resolve = RESOLVE_BENEATH | RESOLVE_NO_SYMLINKS | RESOLVE_NO_MAGICLINKS | RESOLVE_NO_XDEV
    };
    int control_fd = (int) syscall(
            SYS_openat2,
            session->directory_fd,
            name,
            &open_options,
            sizeof(open_options));
    if (control_fd < 0) {
        return fail_with_errno(error_out, errno);
    }

    struct stat control_attributes;
    if (fstat(control_fd, &control_attributes) < 0) {
        int stat_error = errno;
        (void) close(control_fd);
        return fail_with_errno(error_out, stat_error);
    }
    if (!S_ISREG(control_attributes.st_mode)) {
        (void) close(control_fd);
        return fail_with_errno(error_out, EINVAL);
    }

    size_t total = 0;
    while (total < capacity) {
        ssize_t count = read(control_fd, buffer + total, capacity - total);
        if (count < 0) {
            if (errno == EINTR) {
                continue;
            }
            int read_error = errno;
            (void) close(control_fd);
            return fail_with_errno(error_out, read_error);
        }
        if (count == 0) {
            break;
        }
        total += (size_t) count;
    }

    int close_result = close(control_fd);
    if (close_result < 0) {
        return fail_with_errno(error_out, errno);
    }
    *bytes_read = total;
    return 0;
}

/* Close is terminal: the opaque session is freed even if close reports an error. */
int wayang_cgroup_session_close(void *opaque_session, int *error_out) {
    if (error_out != NULL) {
        *error_out = 0;
    }
    if (opaque_session == NULL) {
        return 0;
    }

    struct wayang_cgroup_session *session = opaque_session;
    int close_result = close(session->directory_fd);
    int close_error = errno;
    free(session);
    if (close_result < 0) {
        return fail_with_errno(error_out, close_error);
    }
    return 0;
}
