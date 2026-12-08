package com.safewalk.moderation;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class PiiScannerTest {

    @ParameterizedTest
    @ValueSource(strings = {"010-1234-5678", "01012345678", "010 1234 5678", "010.1234.5678", "02-123-4567", "031-1234-5678", "1588-1234"})
    void phoneNumbersAreMasked(String phone) {
        PiiScanner.Result r = PiiScanner.scan("관리인(" + phone + ")한테 말했는데 안 고쳐줌");

        assertThat(r.types()).containsExactly(PiiScanner.PHONE);
        assertThat(r.masked()).doesNotContain(phone).contains("[PHONE]");
    }

    @ParameterizedTest
    @ValueSource(strings = {"12가3456", "12가 3456", "123가4567", "서울12가3456", "34허 1234"})
    void vehiclePlatesAreMasked(String plate) {
        PiiScanner.Result r = PiiScanner.scan(plate + " 흰색 승합차가 매일 밤 서 있어요");

        assertThat(r.types()).containsExactly(PiiScanner.VEHICLE_PLATE);
        assertThat(r.masked()).contains("[VEHICLE_PLATE]").doesNotContain("3456").doesNotContain("4567").doesNotContain("1234");
    }

    @Test
    void emailIsMasked() {
        PiiScanner.Result r = PiiScanner.scan("문의는 someone.kim@example.co.kr 로");

        assertThat(r.types()).containsExactly(PiiScanner.EMAIL);
        assertThat(r.masked()).isEqualTo("문의는 [EMAIL] 로");
    }

    @Test
    void residentRegistrationNumberIsMaskedNotAsPhone() {
        PiiScanner.Result r = PiiScanner.scan("주민번호 900101-1234567 적힌 지갑을 주웠어요");

        assertThat(r.types()).containsExactly(PiiScanner.RRN);
        assertThat(r.masked()).isEqualTo("주민번호 [RRN] 적힌 지갑을 주웠어요");
    }

    @Test
    void severalKindsAtOnce() {
        PiiScanner.Result r = PiiScanner.scan("12가3456 차주 010-9876-5432, a@b.com");

        assertThat(r.types()).containsExactlyInAnyOrder(PiiScanner.VEHICLE_PLATE, PiiScanner.PHONE, PiiScanner.EMAIL);
        assertThat(r.masked()).doesNotContainPattern("\\d{4}");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "신림동 원룸촌 골목 가로등이 일주일째 꺼져 있어요.",
            "2026년 12월 8일 밤 11시쯤 101동 앞에서",
            "3층 1234호 앞 복도 조명 고장",
            "버스 7016번 정류장 근처 CCTV 없음",
            "강남역 11번 출구 앞 보도블록 파손, 약 30m 구간"})
    void ordinaryReportsHaveNoPii(String text) {
        PiiScanner.Result r = PiiScanner.scan(text);

        assertThat(r.found()).isFalse();
        assertThat(r.masked()).isEqualTo(text);
    }

    @Test
    void nullAndEmpty() {
        assertThat(PiiScanner.scan(null).found()).isFalse();
        assertThat(PiiScanner.scan("").masked()).isEmpty();
    }
}
