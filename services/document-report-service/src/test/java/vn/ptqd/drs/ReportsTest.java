package vn.ptqd.drs;

import static org.assertj.core.api.Assertions.assertThat;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import org.junit.jupiter.api.Test;

class ReportsTest {
    @Test void selectsThursdayCutoffInVietnam() {
        var zone=ZoneId.of("Asia/Ho_Chi_Minh");
        var cutoff=ZonedDateTime.of(2026,11,26,17,0,0,0,zone);
        assertThat(Reports.latestCutoff(cutoff.minusSeconds(1),LocalTime.of(17,0))).isEqualTo(cutoff.minusWeeks(1));
        assertThat(Reports.latestCutoff(cutoff,LocalTime.of(17,0))).isEqualTo(cutoff);
        assertThat(Reports.latestCutoff(cutoff.plusDays(3),LocalTime.of(17,0))).isEqualTo(cutoff);
    }
}
