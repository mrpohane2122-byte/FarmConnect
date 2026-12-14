package com.farmconnect.delivery;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.UUID;

@Service
public class OtpAttemptRecorder {
    private final JdbcTemplate jdbc;

    public OtpAttemptRecorder(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void recordAfterRollback(UUID farmerOrderId, boolean pickup) {
        String column = pickup ? "pickup_otp_attempts" : "delivery_otp_attempts";
        Runnable record = () -> jdbc.update(
                "UPDATE delivery_jobs SET " + column + " = " + column + " + 1 WHERE farmer_order_id = ?",
                farmerOrderId);
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            record.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_ROLLED_BACK) {
                    record.run();
                }
            }
        });
    }
}
