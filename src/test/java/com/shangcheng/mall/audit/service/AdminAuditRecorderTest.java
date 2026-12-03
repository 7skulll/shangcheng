package com.shangcheng.mall.audit.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AdminAuditRecorderTest {

    @Test
    void masksCredentialLikeQueryParameters() {
        assertThat(AdminAuditRecorder.redactQuery("orderNo=SC1&token=abc123"))
                .isEqualTo("orderNo=SC1&token=***");
        assertThat(AdminAuditRecorder.redactQuery("access_token=abc&page=2"))
                .isEqualTo("access_token=***&page=2");
        assertThat(AdminAuditRecorder.redactQuery("signature=deadbeef&timestamp=1"))
                .isEqualTo("signature=***&timestamp=1");
        assertThat(AdminAuditRecorder.redactQuery("password=p%40ss&user=1"))
                .isEqualTo("password=***&user=1");
        assertThat(AdminAuditRecorder.redactQuery("client_secret=s3cr3t"))
                .isEqualTo("client_secret=***");
    }

    @Test
    void keepsHarmlessFiltersReadable() {
        assertThat(AdminAuditRecorder.redactQuery("status=OPEN&offset=0&limit=20"))
                .isEqualTo("status=OPEN&offset=0&limit=20");
    }

    @Test
    void dropsEmptyQueryAndTruncatesLongOnes() {
        assertThat(AdminAuditRecorder.redactQuery(null)).isNull();
        assertThat(AdminAuditRecorder.redactQuery("")).isNull();

        String longQuery = "pathPrefix=/api/v1/admin/" + "x".repeat(1000);
        assertThat(AdminAuditRecorder.redactQuery(longQuery)).hasSize(512);
    }
}
