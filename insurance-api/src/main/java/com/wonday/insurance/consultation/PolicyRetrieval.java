package com.wonday.insurance.consultation;

import com.wonday.insurance.product.PolicyConsultationReader;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/** Small-corpus lexical RAG: article boundaries + Korean character bigrams. No embeddings or external store. */
@Component
public class PolicyRetrieval {
    public record Clause(String id, String title, String text, int startOffset, int endOffset) {}
    public record Match(Long productVersionId, String productName, Integer versionNo, String scope,
            List<PolicyConsultationReader.Product> products, List<Clause> clauses) {}
    private static final Pattern HEADING = Pattern.compile("(?m)^[ \\t]*(제[ \\t]*[0-9]+[ \\t]*조[ \\t]*[（(][^\\n]*)");
    public Match search(PolicyConsultationReader.Document document, String query, boolean personal) {
        String source=document.text();
        if(source==null || source.length()>300_000) throw new IllegalArgumentException("Invalid policy size");
        String expanded=query.replace("면책","면책 보험금을 지급하지 않는 사유")
            .replace("보상","보상 보험금 지급사유");
        if(query.contains("온열") || query.contains("무더위") || query.contains("폭염")) expanded+=" R2 보험금 계산 지급 단계";
        var grams=grams(expanded);
        var candidates=split(source);
        // Positive lexical evidence is required. Irrelevant searches return no passages.
        var scored=new ArrayList<Scored>();
        for(var clause:candidates) {
            var body=grams(clause.text()); var title=grams(clause.title());
            double score=grams.stream().mapToDouble(g -> (body.contains(g)?1:0)+(title.contains(g)?2:0)).sum();
            if(score>0) scored.add(new Scored(clause,score/Math.sqrt(Math.max(1,body.size()))));
        }
        scored.sort(Comparator.comparingDouble(Scored::score).reversed().thenComparingInt(s->s.clause().startOffset()));
        return new Match(document.productVersionId(), bounded(document.productName(),160), document.versionNo(), personal?"CLAIM":"CURRENT_PRODUCT",
            List.of(), scored.stream().limit(4).map(Scored::clause).toList());
    }
    record Scored(Clause clause,double score) {}
    static List<Clause> split(String source) {
        var matcher=HEADING.matcher(source); var starts=new ArrayList<Integer>(); var titles=new HashMap<Integer,String>();
        starts.add(0); titles.put(0,"약관 안내");
        while(matcher.find()) { if(matcher.start()!=0) starts.add(matcher.start()); titles.put(matcher.start(),matcher.group(1).strip()); }
        starts.add(source.length()); var result=new ArrayList<Clause>();
        for(int i=0;i<starts.size()-1;i++) {
            int from=starts.get(i),end=starts.get(i+1);
            for(int at=from;at<end;at+=1200) {
                int to=Math.min(end,at+1200);String text=source.substring(at,to);
                if(!text.isBlank()) result.add(new Clause("p"+at+"-"+to,bounded(titles.get(from),160),text,at,to));
            }
        }
        return List.copyOf(result);
    }
    private static Set<String> grams(String input) {
        String s=input.toLowerCase(Locale.ROOT).replaceAll("[^가-힣a-z0-9]", "");
        var result=new HashSet<String>();
        for(int i=0;i<s.length()-1;i++) result.add(s.substring(i,i+2));
        return result;
    }
    private static String bounded(String s,int max) { return s==null?"보험 약관":s.substring(0,Math.min(max,s.length())); }
}
