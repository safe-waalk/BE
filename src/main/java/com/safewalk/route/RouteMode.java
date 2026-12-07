package com.safewalk.route;

import java.util.Arrays;

/**
 * 경로 탐색 모드와 pgr_dijkstra에 넘길 비용 식.
 * 비용 식은 이 enum 상수에서만 나오므로 SQL에 그대로 끼워 넣어도 외부 입력이 섞이지 않는다.
 */
public enum RouteMode {
    SAFE("COALESCE(safety_cost, cost)", "COALESCE(safety_cost, cost)"),
    SHORTEST("cost", "reverse_cost"),
    HEAT("heat_cost", "heat_cost"),
    RAIN("rain_cost", "rain_cost");

    private final String costExpression;
    private final String reverseCostExpression;

    RouteMode(String costExpression, String reverseCostExpression) {
        this.costExpression = costExpression;
        this.reverseCostExpression = reverseCostExpression;
    }

    public static boolean isSupported(String mode) {
        return Arrays.stream(values()).anyMatch(m -> m.name().equals(mode));
    }

    /**
     * 탐색 범위(envelope) 안의 간선만 pgr_dijkstra에 넘긴다. 서울 전역 그래프(수십만 간선)를 매 요청마다
     * 통째로 읽지 않기 위함이다. envelope 값은 서버가 계산한 double이라 외부 문자열이 섞이지 않는다.
     */
    String edgesSql(SearchEnvelope envelope) {
        return edgesSql(envelope, false);
    }

    /**
     * 밤(night)에는 인적이 드문 지하 구간을 피하도록 비용을 더 얹는다.
     * 폭염(HEAT): 낮에는 지붕 있는 지하보도가 좋은 그늘이라 밤에만 보행자 지하보도를 피한다(지하차도는 비용 식에서 이미 피함).
     * 안전(SAFE): 밤 귀갓길이 목적이라 보행자 지하보도와 지하차도 옆 보도를 모두 피한다.
     * 최단·호우 모드는 낮밤 차이가 없다.
     */
    String edgesSql(SearchEnvelope envelope, boolean night) {
        String nightFactor = "";
        if (night && this == HEAT) {
            nightFactor = " * CASE WHEN underpass = 'PEDESTRIAN' THEN " + NIGHT_UNDERPASS_FACTOR + " ELSE 1 END";
        } else if (night && this == SAFE) {
            nightFactor = " * CASE WHEN underpass IN ('PEDESTRIAN', 'ROAD') THEN " + NIGHT_UNDERPASS_FACTOR + " ELSE 1 END";
        }
        return "SELECT gid AS id, source, target, " + costExpression + nightFactor + " AS cost, "
                + reverseCostExpression + nightFactor + " AS reverse_cost FROM ways"
                + " WHERE the_geom && " + envelope.toSql();
    }

    static final int NIGHT_UNDERPASS_FACTOR = 10;
}
