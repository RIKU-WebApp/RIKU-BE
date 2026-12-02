package RIKU.server.domains.admin.service;

@lombok.extern.slf4j.Slf4j
public final class MemberAdministrationAudit {
    private MemberAdministrationAudit() {}

    public static void record(Long actor, Long target, String action, String value) {
        org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                new org.springframework.transaction.support.TransactionSynchronization() {
                    @Override public void afterCompletion(int status) {
                        log.info("Member administration actor={} target={} action={} value={} outcome={}",
                                actor, target, action, value, status == STATUS_COMMITTED ? "committed" : "rolled_back");
                    }
                });
    }
}
