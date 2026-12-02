package RIKU.server.domains.community;

import java.util.Set;

public record BadgeMembersChanged(Set<Long> members) {
    public BadgeMembersChanged { members = Set.copyOf(members); }
}
