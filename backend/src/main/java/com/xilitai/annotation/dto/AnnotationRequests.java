package com.xilitai.annotation.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.Map;
import java.util.List;

/** 保存操作替换整份集合。三个集合及提交动作共用草稿版本。 */
public final class AnnotationRequests {
    private AnnotationRequests() {}

    public enum Round {
        PROPOSITION(1), RELATION(2);

        private final int number;

        Round(int number) { this.number = number; }

        public int number() { return number; }
    }
    public enum Kind { PROPOSITION, RELATION }
    public enum RelationType { S, A, J, M, I }

    private static final String STABLE_ID = "[A-Za-z0-9_-]{1,64}";

    public record Segment(@NotNull @Pattern(regexp = STABLE_ID) String id,
                          @NotNull @PositiveOrZero Integer charStart,
                          @NotNull @Positive Integer charEnd) {}

    public record Proposition(@NotNull @Pattern(regexp = STABLE_ID) String id,
                              @NotBlank @Size(max = 32) String code,
                              @NotNull @Pattern(regexp = STABLE_ID) String segmentId,
                              @NotNull String text,
                              @Size(max = 8) String labelCode,
                              @Size(max = 8) String subLabelCode) {}

    public record Ref(@NotNull Kind kind, @NotNull @Pattern(regexp = STABLE_ID) String id) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Relation(@NotNull @Pattern(regexp = STABLE_ID) String id,
                           @NotBlank @Size(max = 32) String code, @NotNull RelationType type,
                           @Valid Ref fromRef, @Valid Ref toRef,
                           List<@NotNull @Valid Ref> memberRefs) {}

    public record SaveSegments(@NotNull @PositiveOrZero Integer expectedVersion,
                               @NotNull List<@NotNull @Valid Segment> segments) {}

    public record SavePropositions(@NotNull @PositiveOrZero Integer expectedVersion,
                                   @NotNull List<@NotNull @Valid Proposition> propositions) {}

    public record SaveRelations(@NotNull @PositiveOrZero Integer expectedVersion,
                               @NotNull List<@NotNull @Valid Relation> relations) {}

    public record Submit(@NotNull @PositiveOrZero Integer expectedVersion, @NotNull Round round) {}

    public record Withdraw(@NotNull @PositiveOrZero Integer expectedVersion,
                           @NotNull @Positive Long submissionId) {}

    /** 责任裁定者确认统一切分：expectedVersions 为 annotatorId -> 候选草稿版本。 */
    public record PublishSegmentation(@NotEmpty Map<@NotNull @Positive Long, @NotNull @PositiveOrZero Integer> expectedVersions,
                                      @NotEmpty List<@NotNull @Valid Segment> segments) {}
}
