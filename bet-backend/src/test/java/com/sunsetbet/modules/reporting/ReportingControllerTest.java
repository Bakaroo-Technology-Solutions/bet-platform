package com.sunsetbet.modules.reporting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.util.List;
import java.time.LocalDate;
import java.time.Instant;
import java.io.StringWriter;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

class ReportingControllerTest {
    @Test void catalogSeparatesReportsByUnderlyingDomainPermissions(){
        var controller=new ReportingController(mock(JdbcTemplate.class));
        var finance=new TestingAuthenticationToken("42","n/a",List.of(new SimpleGrantedAuthority("PERM_FINANCE_LEDGER_READ")));
        var financeReports=(List<?>)controller.catalog(finance).get("reports");
        assertThat(financeReports).hasSize(10);
        assertThat(financeReports.toString()).contains("wallet-liabilities","cash-flow").doesNotContain("fraud-alerts","account-activity");
        var player=new TestingAuthenticationToken("42","n/a",List.of(new SimpleGrantedAuthority("PERM_PLAYER_REGISTRATION_READ")));
        assertThat((List<?>)controller.catalog(player).get("reports")).hasSize(4);
    }

    @Test void operationalReadDoesNotGrantFinancialOrPlayerReports(){
        var controller=new ReportingController(mock(JdbcTemplate.class));
        var operations=new TestingAuthenticationToken("42","n/a",List.of(new SimpleGrantedAuthority("PERM_REPORTS_READ")));
        var reports=(List<?>)controller.catalog(operations).get("reports");
        assertThat(reports).hasSize(4);
        assertThat(reports.toString()).contains("notification-delivery","scheduled-job-executions").doesNotContain("financial/ledger","registrations");
    }

    @Test void reportDatesResolveToInclusiveLocalDaysAndValidateZoneAndRange(){
        var controller=new ReportingController(mock(JdbcTemplate.class));
        var range=controller.range(LocalDate.parse("2026-01-01"),LocalDate.parse("2026-01-01"),"Africa/Addis_Ababa");
        assertThat(range.from()).isEqualTo(Instant.parse("2025-12-31T21:00:00Z"));
        assertThat(range.to()).isEqualTo(Instant.parse("2026-01-01T21:00:00Z"));
        org.assertj.core.api.Assertions.assertThatThrownBy(()->controller.range(LocalDate.parse("2026-01-02"),LocalDate.parse("2026-01-01"),"UTC")).isInstanceOf(IllegalArgumentException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(()->controller.range(LocalDate.parse("2026-01-01"),LocalDate.parse("2026-01-01"),"not/a-zone")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test void csvEscapesQuotesAndNeutralizesSpreadsheetFormulas() throws Exception {
        var csv=new StringWriter();ReportingController.writeCsv(csv,List.of("=HYPERLINK(\"https://bad\")","ordinary, value"));
        assertThat(csv.toString()).isEqualTo("\"'=HYPERLINK(\"\"https://bad\"\")\",\"ordinary, value\"\r\n");
    }
}
