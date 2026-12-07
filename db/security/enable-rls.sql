-- Supabase Data API(PostgREST) 노출 차단: public 스키마 테이블에 RLS(행 수준 보안)를 켠다.
-- 정책 없이 켜면 anon/authenticated 키로는 아무 행도 읽거나 쓸 수 없다. BE는 테이블 소유 역할로 붙으므로 영향이 없다.
-- FE는 Supabase를 직접 쓰지 않으므로 대시보드에서 Data API 자체를 꺼도 된다.
-- 실행: psql "<Supabase 접속 문자열>" -f db/security/enable-rls.sql   (몇 번 실행해도 같은 결과)
DO $$
DECLARE t TEXT;
BEGIN
    FOREACH t IN ARRAY ARRAY['report', 'crime_zone', 'cctv', 'security_light', 'safety_bell',
                             'ways', 'ways_vertices_pgr', 'flood_trace', 'cooling_shelter',
                             'configuration', 'pointsofinterest']
    LOOP
        IF to_regclass('public.' || t) IS NOT NULL THEN
            EXECUTE format('ALTER TABLE public.%I ENABLE ROW LEVEL SECURITY', t);
            RAISE NOTICE 'RLS on: %', t;
        END IF;
    END LOOP;
END $$;

-- 확인: rowsecurity가 false인 public 테이블이 남아 있으면 Security Advisor에서도 경고가 뜬다
SELECT tablename, rowsecurity FROM pg_tables WHERE schemaname = 'public' ORDER BY rowsecurity, tablename;
