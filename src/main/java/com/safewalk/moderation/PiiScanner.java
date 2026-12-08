package com.safewalk.moderation;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 정규식으로 잡히는 개인정보를 찾아 가린다. LLM에는 가린 본문만 보낸다.
 * LLM이 놓치는 형식이 정해진 값(전화번호·차량번호 등)을 먼저 확실하게 잡는 용도다. 실명·상세 주소는 LLM이 맡는다.
 */
public final class PiiScanner {

    public static final String RRN = "RRN";
    public static final String PHONE = "PHONE";
    public static final String VEHICLE_PLATE = "VEHICLE_PLATE";
    public static final String EMAIL = "EMAIL";

    // 순서가 중요하다: 주민번호(13자리)를 전화번호보다 먼저 가린다
    private static final Map<String, Pattern> PATTERNS = new LinkedHashMap<>();

    static {
        PATTERNS.put(EMAIL, Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}"));
        PATTERNS.put(RRN, Pattern.compile("(?<!\\d)\\d{2}(?:0[1-9]|1[0-2])(?:0[1-9]|[12]\\d|3[01])\\s?-?\\s?[1-8]\\d{6}(?!\\d)"));
        // 휴대전화 010-1234-5678, 01012345678, 010 1234 5678 / 지역번호 02-123-4567, 031-1234-5678 / 대표번호 1588-1234
        PATTERNS.put(PHONE, Pattern.compile(
                "(?<!\\d)(?:01[016789][-.\\s]?\\d{3,4}[-.\\s]?\\d{4}"
                        + "|0(?:2|[3-6][1-5])[-.)\\s]\\s?\\d{3,4}[-.\\s]\\d{4}"
                        + "|1[5-9]\\d{2}-\\d{4})(?!\\d)"));
        // 12가3456, 123가 4567, 서울12가3456. 가운데 글자는 번호판에 쓰는 한글로 좁혀 '3층 1234호' 같은 오탐을 줄인다
        PATTERNS.put(VEHICLE_PLATE, Pattern.compile(
                "(?<!\\d)\\d{2,3}\\s?[가나다라마거너더러머버서어저고노도로모보소오조구누두루무부수우주아바사자배하허호]\\s?\\d{4}(?!\\d)"));
    }

    private PiiScanner() {
    }

    public record Result(String masked, Set<String> types) {
        public boolean found() {
            return !types.isEmpty();
        }
    }

    public static Result scan(String text) {
        if (text == null || text.isEmpty()) {
            return new Result(text == null ? "" : text, Set.of());
        }
        String masked = text;
        Set<String> types = new LinkedHashSet<>();
        for (Map.Entry<String, Pattern> e : PATTERNS.entrySet()) {
            Matcher m = e.getValue().matcher(masked);
            if (m.find()) {
                types.add(e.getKey());
                masked = m.replaceAll("[" + e.getKey() + "]");
            }
        }
        return new Result(masked, Set.copyOf(types));
    }
}
