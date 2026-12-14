package com.xilitai.teach.compare;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 默认比对实现（D 域）。
 *
 * <p>按命题与关系归一化比对，结论代码对齐需求附录 B-22：</p>
 * <ul>
 *   <li>命题：OK 一致 / MI 漏标 / MU 多标 / LD 标签不一致 / RD 范围不一致</li>
 *   <li>关系：RM 缺失 / RX 多余 / RT 类型不同 / RR 方向相反</li>
 * </ul>
 *
 * <p>匹配口径（对齐 design-doc 2026-12-14 第 5 条三步判定）：</p>
 * <ol>
 *   <li>命题按字符范围是否重叠完成 MI/MU 配对；</li>
 *   <li>对已配对项判标签，标签不同为 LD；</li>
 *   <li>最后判区间，标签相同但起止不同为 RD（不再用 80% 阈值，见 design-doc 第 4 条）。</li>
 * </ol>
 * <p>关系以有序端点对 (from,to) 判定同源，方向参与判定。</p>
 */
@Component
public class DefaultCompareStrategy implements CompareStrategy {

    @Override
    public CompareResultVO compare(NormalizedContent studentContent, NormalizedContent answerContent) {
        List<NormProposition> stuProps = studentContent.propositions() == null
                ? List.of() : studentContent.propositions();
        List<NormProposition> ansProps = answerContent.propositions() == null
                ? List.of() : answerContent.propositions();
        List<NormRelation> stuRels = studentContent.relations() == null
                ? List.of() : studentContent.relations();
        List<NormRelation> ansRels = answerContent.relations() == null
                ? List.of() : answerContent.relations();

        List<String> matched = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        List<String> extra = new ArrayList<>();
        List<CompareResultVO.PropCompareItem> propItems = new ArrayList<>();
        List<CompareResultVO.RelCompareItem> relItems = new ArrayList<>();

        // ---- 命题比对 ----
        // ansProps 记录是否已被作答匹配（范围重叠即消耗）
        boolean[] ansConsumed = new boolean[ansProps.size()];

        for (NormProposition sp : stuProps) {
            int matchIdx = findOverlap(sp, ansProps, ansConsumed);
            if (matchIdx < 0) {
                // 作答有、标准答案无 → 多标 MU
                extra.add(propRef(sp.seqNo()));
                propItems.add(new CompareResultVO.PropCompareItem(
                        propRef(sp.seqNo()), null, "MU", null));
                continue;
            }
            NormProposition ap = ansProps.get(matchIdx);
            ansConsumed[matchIdx] = true;
            if (sameSpan(sp, ap)) {
                if (sameLabel(sp, ap)) {
                    // 范围与标签均同 → 一致 OK
                    matched.add(propRef(sp.seqNo()));
                    propItems.add(new CompareResultVO.PropCompareItem(
                            propRef(sp.seqNo()), propRef(ap.seqNo()), "OK", propRef(ap.seqNo())));
                } else {
                    // 范围同、标签不同 → 标签不一致 LD
                    propItems.add(new CompareResultVO.PropCompareItem(
                            propRef(sp.seqNo()), propRef(ap.seqNo()), "LD", propRef(ap.seqNo())));
                }
            } else if (!sameLabel(sp, ap)) {
                // 范围部分重叠、标签不同 → 先判标签 LD（对齐 design-doc 三步判定：配对→判标签→判区间）
                propItems.add(new CompareResultVO.PropCompareItem(
                        propRef(sp.seqNo()), propRef(ap.seqNo()), "LD", propRef(ap.seqNo())));
            } else {
                // 范围部分重叠、标签相同 → 范围不一致 RD（标签相同但起止不同即 RD，不再用 80% 阈值）
                propItems.add(new CompareResultVO.PropCompareItem(
                        propRef(sp.seqNo()), propRef(ap.seqNo()), "RD", propRef(ap.seqNo())));
            }
        }
        // 标准答案剩余未被匹配的 → 漏标 MI
        for (int i = 0; i < ansProps.size(); i++) {
            if (!ansConsumed[i]) {
                NormProposition ap = ansProps.get(i);
                missing.add(propRef(ap.seqNo()));
                propItems.add(new CompareResultVO.PropCompareItem(
                        null, propRef(ap.seqNo()), "MI", propRef(ap.seqNo())));
            }
        }

        // ---- 关系比对 ----
        // 方向参与判定：有序端点对 (from,to) 相同为同源；端点集合相同但方向相反 → RR；类型不同 → RT
        Map<String, NormRelation> ansRelMap = new LinkedHashMap<>();
        for (NormRelation ar : ansRels) {
            ansRelMap.put(relKey(ar), ar);
        }
        for (NormRelation sr : stuRels) {
            NormRelation ar = ansRelMap.get(relKey(sr));
            if (ar == null) {
                // 检查是否存在方向相反的端点对 → RR
                NormRelation reverse = ansRels.stream()
                        .filter(a -> reverseKey(sr).equals(relKey(a)))
                        .findFirst().orElse(null);
                if (reverse != null) {
                    relItems.add(new CompareResultVO.RelCompareItem(
                            relRef(sr.seqNo()), relRef(reverse.seqNo()), "RR"));
                } else {
                    // 完全无对应 → 多余 RX
                    relItems.add(new CompareResultVO.RelCompareItem(
                            relRef(sr.seqNo()), null, "RX"));
                }
                continue;
            }
            if (!sr.relType().equals(ar.relType())) {
                // 端点同、类型不同 → 类型不同 RT
                relItems.add(new CompareResultVO.RelCompareItem(
                        relRef(sr.seqNo()), relRef(ar.seqNo()), "RT"));
            } else {
                // 端点与类型均同 → 一致
                matched.add(relRef(sr.seqNo()));
            }
        }
        // 标准答案关系未被作答覆盖 → 缺失 RM
        for (NormRelation ar : ansRels) {
            boolean covered = stuRels.stream().anyMatch(sr -> relKey(sr).equals(relKey(ar)));
            if (!covered) {
                relItems.add(new CompareResultVO.RelCompareItem(
                        null, relRef(ar.seqNo()), "RM"));
            }
        }

        double score = computeScore(ansProps.size(), ansRels.size(), matched.size());
        return new CompareResultVO(matched, missing, extra, propItems, relItems, score);
    }

    /** 命题按范围重叠判定同源；优先精确匹配，其次首个重叠。 */
    private int findOverlap(NormProposition sp, List<NormProposition> ansProps, boolean[] consumed) {
        for (int i = 0; i < ansProps.size(); i++) {
            if (consumed[i]) {
                continue;
            }
            NormProposition ap = ansProps.get(i);
            if (sp.charStart() < ap.charEnd() && ap.charStart() < sp.charEnd()) {
                return i;
            }
        }
        return -1;
    }

    private boolean sameSpan(NormProposition a, NormProposition b) {
        return a.charStart() == b.charStart() && a.charEnd() == b.charEnd();
    }

    private boolean sameLabel(NormProposition a, NormProposition b) {
        return java.util.Objects.equals(a.labelL1(), b.labelL1())
                && java.util.Objects.equals(a.labelL2(), b.labelL2());
    }

    /** 关系同源键：有序端点对 (from|to)，方向参与判定。 */
    private String relKey(NormRelation r) {
        return normalize(r.fromSeq()) + "|" + normalize(r.toSeq());
    }

    /** 方向相反的端点对键。 */
    private String reverseKey(NormRelation r) {
        return normalize(r.toSeq()) + "|" + normalize(r.fromSeq());
    }

    private String normalize(String seq) {
        return seq == null ? "" : seq.trim();
    }

    private String propRef(int seqNo) {
        return String.valueOf(seqNo);
    }

    private String relRef(int seqNo) {
        return String.valueOf(seqNo);
    }

    /** 得分：匹配条目占标准答案总条目的百分比，0~100。 */
    private double computeScore(int totalProps, int totalRels, int matchedCount) {
        int total = totalProps + totalRels;
        if (total == 0) {
            return 0.0;
        }
        return Math.round((matchedCount * 100.0 / total) * 100.0) / 100.0;
    }
}
