import com.thock.keyboard.CorrectionBatch;
import java.util.*;

public class CorrectionBatchTest {
    static void eq(String label, Object actual, Object expected) {
        if (!expected.equals(actual)) throw new AssertionError(label + ": " + actual + " != " + expected);
    }
    public static void main(String[] args) {
        Map<String, String> rules = new HashMap<>();
        rules.put("고ㅓ", "과"); rules.put("하규", "학"); rules.put("시류", "실");
        CorrectionBatch.Result a = CorrectionBatch.apply("고ㅓ하규교시류", rules);
        eq("three rules", a.text, "과학교실");
        eq("all hits", a.hits, Arrays.asList("고ㅓ", "하규", "시류"));
        CorrectionBatch.Result b = CorrectionBatch.apply("고ㅓ고ㅓ", rules);
        eq("repeated rule", b.text, "과과"); eq("repeat hits", b.hits.size(), 2);
        rules.clear(); rules.put("다짐", "가짐");
        eq("ordinary midword untouched", CorrectionBatch.apply("각다짐", rules).text, "각다짐");
        rules.clear(); rules.put("고ㅓ", "과"); rules.put("고ㅓ일", "과일");
        eq("longest match", CorrectionBatch.apply("고ㅓ일", rules).text, "과일");
        rules.clear(); rules.put("고ㅓ", "보ㅓ"); rules.put("보ㅓ", "봐");
        eq("no recursive substitution", CorrectionBatch.apply("고ㅓ", rules).text, "보ㅓ");
        rules.clear(); rules.put("고ㅓ", "과"); rules.put("가나", "다라");
        eq("word boundary", CorrectionBatch.apply("고ㅓ 각가나", rules).text, "과 각가나");
        System.out.println("PASS");
    }
}
