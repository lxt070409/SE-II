package com.xilitai.adjudication.service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 跨版本条目对齐（UC-13 比对多版本标注，设计说明书 7.3）。
 *
 * <p>系统只做能确定性判断的事：把各版本的命题按「标签 + 字符区间」配对、把关系按「端点集合」配对，
 * 配不上的条目说明只在部分版本出现，同样算分歧。本类不判定哪一版正确，也不给出推荐。</p>
 */
public final class ComparisonAligner {

    /** 比对输入：一个有效提交版本及其快照。 */
    public record Input(long versionId, SnapshotParser.Snapshot snapshot) {
    }

    /**
     * 某版本在某条目上的取值。
     *
     * <p>命题轮带 charStart/charEnd（比对时取自该版本的切分快照，供首轮定稿的区间完整性检查使用）；
     * 关系轮这两个字段为 null。</p>
     */
    public record Form(long versionId, boolean present, String text, String labelCode,
                       String relationType, String subjectKey, String objectKey,
                       Integer charStart, Integer charEnd, List<String> memberKeys) {

        public Form(long versionId, boolean present, String text, String labelCode,
                    String relationType, String subjectKey, String objectKey,
                    Integer charStart, Integer charEnd) {
            this(versionId, present, text, labelCode, relationType, subjectKey, objectKey,
                    charStart, charEnd, null);
        }
    }

    /** 对齐后的条目。 */
    public record Item(String itemKey, String itemType, boolean conflict, List<Form> forms) {

        public Item {
            forms = forms == null ? List.of() : List.copyOf(forms);
        }
    }

    /** 对齐结果：命题条目与关系条目，均按稳定顺序排列。 */
    public record Aligned(List<Item> propositions, List<Item> relations) {

        public Aligned {
            propositions = propositions == null ? List.of() : List.copyOf(propositions);
            relations = relations == null ? List.of() : List.copyOf(relations);
        }
    }

    private ComparisonAligner() {
    }

    private record PropEntry(String id, String code, int start, int end, String text, String label) {
    }

    private static final class PropGroup {
        private final Map<Long, PropEntry> byVersion = new LinkedHashMap<>();
        private String key;
    }

    private record RelEntry(String id, String code, String type,
                            SnapshotParser.Ref from, SnapshotParser.Ref to,
                            List<SnapshotParser.Ref> members) {
    }

    private record Task(long versionId, int order, RelEntry entry) {
    }

    private static final class RelGroup {
        private final Map<Long, RelEntry> byVersion = new LinkedHashMap<>();
        private String key;
        private int order = Integer.MAX_VALUE;
    }

    private record RelValue(String type, String subject, String object, List<String> members) {
    }

    /**
     * 对齐所有版本。
     *
     * @param inputs 参与比对的版本，按提交时间升序
     */
    public static Aligned align(List<Input> inputs) {
        List<Input> versions = inputs == null ? List.of() : inputs;
        List<PropGroup> propGroups = alignPropositions(versions);

        Map<Long, Map<String, String>> propKeyByVersion = new HashMap<>();
        for (PropGroup g : propGroups) {
            for (Map.Entry<Long, PropEntry> e : g.byVersion.entrySet()) {
                propKeyByVersion.computeIfAbsent(e.getKey(), k -> new HashMap<>())
                        .put(e.getValue().id(), g.key);
            }
        }

        List<Item> propItems = toPropItems(propGroups, versions);
        RelationAlignment rel = alignRelations(versions, propKeyByVersion);
        List<Item> relItems = toRelItems(rel.groups(), versions, propKeyByVersion, rel.relKeys());
        return new Aligned(propItems, relItems);
    }

    // ------------------------------------------------------------------ 命题

    private static List<PropGroup> alignPropositions(List<Input> versions) {
        List<PropGroup> groups = new ArrayList<>();
        for (Input in : versions) {
            long vid = in.versionId();
            Map<String, int[]> ranges = new HashMap<>();
            for (SnapshotParser.Segment s : in.snapshot().segments()) {
                ranges.put(s.id(), new int[]{s.charStart(), s.charEnd()});
            }
            List<PropEntry> entries = new ArrayList<>();
            for (SnapshotParser.Prop p : in.snapshot().props()) {
                int[] range = ranges.get(p.segmentId());
                int start = range == null ? 0 : range[0];
                int end = range == null ? 0 : range[1];
                entries.add(new PropEntry(p.id(), p.code(), start, end, p.text(), label(p)));
            }
            entries.sort(Comparator.comparingInt(PropEntry::start)
                    .thenComparingInt(PropEntry::end)
                    .thenComparing(e -> nullToEmpty(e.label()))
                    .thenComparing(e -> nullToEmpty(e.code()))
                    .thenComparing(e -> nullToEmpty(e.id())));

            // 第一遍：标签与区间完全一致
            List<PropEntry> remaining = new ArrayList<>();
            for (PropEntry e : entries) {
                PropGroup match = null;
                for (PropGroup g : groups) {
                    if (g.byVersion.containsKey(vid)) {
                        continue;
                    }
                    PropEntry anchor = first(g);
                    if (anchor.start() == e.start() && anchor.end() == e.end()
                            && nullToEmpty(anchor.label()).equals(nullToEmpty(e.label()))) {
                        match = g;
                        break;
                    }
                }
                if (match != null) {
                    match.byVersion.put(vid, e);
                } else {
                    remaining.add(e);
                }
            }

            // 第二遍：同一标签、区间重合度达到 0.5 的视为同一条目
            List<PropEntry> still = new ArrayList<>();
            for (PropEntry e : remaining) {
                PropGroup best = null;
                double bestSim = 0;
                for (PropGroup g : groups) {
                    if (g.byVersion.containsKey(vid)) {
                        continue;
                    }
                    PropEntry anchor = first(g);
                    if (!nullToEmpty(anchor.label()).equals(nullToEmpty(e.label()))) {
                        continue;
                    }
                    double sim = overlapRatio(anchor, e);
                    if (sim >= 0.5 && sim > bestSim) {
                        best = g;
                        bestSim = sim;
                    }
                }
                if (best != null) {
                    best.byVersion.put(vid, e);
                } else {
                    still.add(e);
                }
            }

            // 第三遍：其余各自成组
            for (PropEntry e : still) {
                PropGroup g = new PropGroup();
                g.byVersion.put(vid, e);
                groups.add(g);
            }
        }

        groups.sort(Comparator.comparingInt(ComparisonAligner::minStart)
                .thenComparingInt(ComparisonAligner::maxEnd)
                .thenComparing(g -> nullToEmpty(first(g).label()))
                .thenComparing(g -> nullToEmpty(first(g).code()))
                .thenComparing(g -> nullToEmpty(first(g).id())));

        Set<String> usedKeys = new HashSet<>();
        for (PropGroup g : groups) {
            PropEntry anchor = first(g);
            g.key = uniqueKey(usedKeys, anchor.code(), anchor.id());
        }
        return groups;
    }

    private static List<Item> toPropItems(List<PropGroup> groups, List<Input> versions) {
        List<Item> items = new ArrayList<>();
        for (PropGroup g : groups) {
            List<Form> forms = new ArrayList<>();
            boolean presentAll = true;
            boolean allEqual = true;
            PropEntry firstValue = null;
            for (Input in : versions) {
                PropEntry e = g.byVersion.get(in.versionId());
                if (e == null) {
                    presentAll = false;
                    forms.add(new Form(in.versionId(), false, null, null, null, null, null, null, null));
                    continue;
                }
                forms.add(new Form(in.versionId(), true, e.text(), e.label(), null, null, null,
                        e.start(), e.end()));
                if (firstValue == null) {
                    firstValue = e;
                } else if (!samePropValue(firstValue, e)) {
                    allEqual = false;
                }
            }
            items.add(new Item(g.key, "PROPOSITION", !presentAll || !allEqual, forms));
        }
        return items;
    }

    private static boolean samePropValue(PropEntry a, PropEntry b) {
        return a.start() == b.start() && a.end() == b.end()
                && nullToEmpty(a.label()).equals(nullToEmpty(b.label()))
                && nullToEmpty(a.text()).equals(nullToEmpty(b.text()));
    }

    // ------------------------------------------------------------------ 关系

    private record RelationAlignment(List<RelGroup> groups, Map<Long, Map<String, String>> relKeys) {
    }

    private static RelationAlignment alignRelations(List<Input> versions,
                                                    Map<Long, Map<String, String>> propKeyByVersion) {
        Map<Long, Integer> versionOrder = new HashMap<>();
        for (int i = 0; i < versions.size(); i++) {
            versionOrder.put(versions.get(i).versionId(), i);
        }

        List<Task> pending = new ArrayList<>();
        for (Input in : versions) {
            int order = 0;
            for (SnapshotParser.Rel r : in.snapshot().rels()) {
                RelEntry e = new RelEntry(r.id(), r.code(), r.type(), r.fromRef(), r.toRef(), r.memberRefs());
                pending.add(new Task(in.versionId(), order++, e));
            }
        }

        Map<Long, Map<String, String>> relKeys = new HashMap<>();
        Map<String, Integer> signatureCounter = new HashMap<>();
        Set<String> usedKeys = new HashSet<>();
        List<RelGroup> groups = new ArrayList<>();

        while (!pending.isEmpty()) {
            List<Task> ready = new ArrayList<>();
            List<Task> blocked = new ArrayList<>();
            for (Task t : pending) {
                if (allRelRefsResolved(t, relKeys)) {
                    ready.add(t);
                } else {
                    blocked.add(t);
                }
            }
            boolean fallback = false;
            if (ready.isEmpty()) {
                ready = blocked;
                blocked = List.of();
                fallback = true;
            }
            ready.sort(Comparator.comparingInt((Task t) -> versionOrder.getOrDefault(t.versionId(), 0))
                    .thenComparingInt(Task::order));

            Map<String, List<Task>> bySignature = new LinkedHashMap<>();
            for (Task t : ready) {
                String sig = endpointSignature(t, propKeyByVersion, relKeys);
                bySignature.computeIfAbsent(sig, k -> new ArrayList<>()).add(t);
            }

            for (Map.Entry<String, List<Task>> entry : bySignature.entrySet()) {
                Map<Integer, List<Task>> byOccurrence = new LinkedHashMap<>();
                for (Task t : entry.getValue()) {
                    String counterKey = t.versionId() + "|" + entry.getKey();
                    int occurrence = signatureCounter.merge(counterKey, 1, Integer::sum) - 1;
                    byOccurrence.computeIfAbsent(occurrence, k -> new ArrayList<>()).add(t);
                }
                for (List<Task> members : byOccurrence.values()) {
                    RelGroup g = new RelGroup();
                    for (Task t : members) {
                        g.byVersion.putIfAbsent(t.versionId(), t.entry());
                        g.order = Math.min(g.order, t.order());
                    }
                    RelEntry anchor = g.byVersion.values().iterator().next();
                    g.key = uniqueKey(usedKeys, anchor.code(), anchor.id());
                    for (Task t : members) {
                        relKeys.computeIfAbsent(t.versionId(), k -> new HashMap<>()).put(t.entry().id(), g.key);
                    }
                    groups.add(g);
                }
            }

            pending = blocked;
            if (fallback) {
                break;
            }
        }

        groups.sort(Comparator.comparingInt((RelGroup g) -> g.order)
                .thenComparing(g -> nullToEmpty(g.key)));
        return new RelationAlignment(groups, relKeys);
    }

    private static List<Item> toRelItems(List<RelGroup> groups, List<Input> versions,
                                         Map<Long, Map<String, String>> propKeyByVersion,
                                         Map<Long, Map<String, String>> relKeys) {
        List<Item> items = new ArrayList<>();
        for (RelGroup g : groups) {
            List<Form> forms = new ArrayList<>();
            boolean presentAll = true;
            boolean allEqual = true;
            RelValue firstValue = null;
            for (Input in : versions) {
                RelEntry e = g.byVersion.get(in.versionId());
                if (e == null) {
                    presentAll = false;
                    forms.add(new Form(in.versionId(), false, null, null, null, null, null, null, null));
                    continue;
                }
                RelValue v = relValue(e, in.versionId(), propKeyByVersion, relKeys);
                forms.add(new Form(in.versionId(), true, null, null, v.type(), v.subject(), v.object(),
                        null, null, v.members()));
                if (firstValue == null) {
                    firstValue = v;
                } else if (!firstValue.equals(v)) {
                    allEqual = false;
                }
            }
            items.add(new Item(g.key, "RELATION", !presentAll || !allEqual, forms));
        }
        return items;
    }

    /** 关系取值：类型 + 起点/终点（I 类为成员集合），用于判断各版本是否一致。 */
    private static RelValue relValue(RelEntry e, long vid,
                                     Map<Long, Map<String, String>> propKeyByVersion,
                                     Map<Long, Map<String, String>> relKeys) {
        if ("I".equalsIgnoreCase(nullToEmpty(e.type()))) {
            List<String> tokens = new ArrayList<>();
            for (SnapshotParser.Ref r : e.members()) {
                tokens.add(token(r, vid, propKeyByVersion, relKeys));
            }
            Collections.sort(tokens);
            return new RelValue(e.type(), null, null, List.copyOf(tokens));
        }
        return new RelValue(
                e.type(),
                token(e.from(), vid, propKeyByVersion, relKeys),
                token(e.to(), vid, propKeyByVersion, relKeys),
                null);
    }

    /** 配对签名只看端点集合，不看类型和方向：类型不一致（RT）与方向相反（RR）要能被后来的裁定识别。 */
    private static String endpointSignature(Task t, Map<Long, Map<String, String>> propKeyByVersion,
                                            Map<Long, Map<String, String>> relKeys) {
        RelEntry e = t.entry();
        List<String> tokens = new ArrayList<>();
        if ("I".equalsIgnoreCase(nullToEmpty(e.type()))) {
            for (SnapshotParser.Ref r : e.members()) {
                tokens.add(token(r, t.versionId(), propKeyByVersion, relKeys));
            }
        } else {
            tokens.add(token(e.from(), t.versionId(), propKeyByVersion, relKeys));
            tokens.add(token(e.to(), t.versionId(), propKeyByVersion, relKeys));
        }
        Collections.sort(tokens);
        return String.join("|", tokens);
    }

    private static boolean allRelRefsResolved(Task t, Map<Long, Map<String, String>> relKeys) {
        Map<String, String> resolved = relKeys.getOrDefault(t.versionId(), Map.of());
        RelEntry e = t.entry();
        List<SnapshotParser.Ref> refs = new ArrayList<>();
        if (e.from() != null) {
            refs.add(e.from());
        }
        if (e.to() != null) {
            refs.add(e.to());
        }
        refs.addAll(e.members());
        for (SnapshotParser.Ref r : refs) {
            if (r != null && "RELATION".equalsIgnoreCase(nullToEmpty(r.kind()))
                    && !resolved.containsKey(r.id())) {
                return false;
            }
        }
        return true;
    }

    private static String token(SnapshotParser.Ref r, long vid,
                                Map<Long, Map<String, String>> propKeyByVersion,
                                Map<Long, Map<String, String>> relKeys) {
        if (r == null || r.id() == null) {
            return "?";
        }
        if ("RELATION".equalsIgnoreCase(nullToEmpty(r.kind()))) {
            String key = relKeys.getOrDefault(vid, Map.of()).get(r.id());
            return key != null ? key : "?r:" + r.id();
        }
        String key = propKeyByVersion.getOrDefault(vid, Map.of()).get(r.id());
        return key != null ? key : "?p:" + r.id();
    }

    // ------------------------------------------------------------------ 工具

    private static String label(SnapshotParser.Prop p) {
        if (p.subLabelCode() != null && !p.subLabelCode().isBlank()) {
            return p.subLabelCode();
        }
        return p.labelCode() == null ? "" : p.labelCode();
    }

    private static PropEntry first(PropGroup g) {
        return g.byVersion.values().iterator().next();
    }

    private static int minStart(PropGroup g) {
        return g.byVersion.values().stream().mapToInt(PropEntry::start).min().orElse(0);
    }

    private static int maxEnd(PropGroup g) {
        return g.byVersion.values().stream().mapToInt(PropEntry::end).max().orElse(0);
    }

    private static double overlapRatio(PropEntry a, PropEntry b) {
        int overlap = Math.max(0, Math.min(a.end(), b.end()) - Math.max(a.start(), b.start()));
        int union = Math.max(a.end(), b.end()) - Math.min(a.start(), b.start());
        if (union <= 0) {
            return 0;
        }
        return (double) overlap / union;
    }

    private static String uniqueKey(Set<String> used, String code, String id) {
        String base = code != null && !code.isBlank() ? code : (id != null && !id.isBlank() ? id : "?");
        if (base.length() > 64) {
            base = base.substring(0, 64);
        }
        String key = base;
        int suffix = 2;
        while (!used.add(key)) {
            String prefix = base.length() > 58 ? base.substring(0, 58) : base;
            key = prefix + "#" + suffix;
            suffix++;
        }
        return key;
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }
}
