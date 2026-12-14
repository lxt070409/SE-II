package com.xilitai.teach;

// M0 占位：教学域空壳 Controller（10 端点空签名）
// 对应 A 决策 2026-12-13-A-M0.md 第 155-157 行「D · 教学与认证（10，占位）」。
// 端点清单（第 157 行）：
//   auth.login、auth.logout、teach.listSamples、teach.createSample、
//   teach.publishExercise、teach.listExercises、teach.getExercise、
//   teach.saveAnswer、teach.submitAnswer、teach.getComparison。
// 本文件为占位存档，不参与编译。

public class TeachControllerPlaceholder {

    // ---- 样例（UC-19）----
    // @GetMapping("/teach/samples")            -> teach.listSamples   （占位）
    // @PostMapping("/teach/samples")           -> teach.createSample  （占位）

    // ---- 练习（UC-20）----
    // @PostMapping("/teach/exercises")         -> teach.publishExercise（占位）
    // @GetMapping("/teach/exercises")          -> teach.listExercises （占位）
    // @GetMapping("/teach/exercises/{id}")     -> teach.getExercise   （占位）

    // ---- 作答（UC-21）----
    // @PostMapping("/teach/exercises/{id}/answers/save")   -> teach.saveAnswer   （占位）
    // @PostMapping("/teach/exercises/{id}/answers/submit") -> teach.submitAnswer （占位）

    // ---- 比对（UC-22）----
    // @GetMapping("/teach/exercises/{id}/comparison")      -> teach.getComparison（占位）

    // public ApiResponse<?> listSamples() { throw new UnsupportedOperationException("M0 占位"); }
    // public ApiResponse<?> createSample() { throw new UnsupportedOperationException("M0 占位"); }
    // public ApiResponse<?> publishExercise() { throw new UnsupportedOperationException("M0 占位"); }
    // public ApiResponse<?> listExercises() { throw new UnsupportedOperationException("M0 占位"); }
    // public ApiResponse<?> getExercise() { throw new UnsupportedOperationException("M0 占位"); }
    // public ApiResponse<?> saveAnswer() { throw new UnsupportedOperationException("M0 占位"); }
    // public ApiResponse<?> submitAnswer() { throw new UnsupportedOperationException("M0 占位"); }
    // public ApiResponse<?> getComparison() { throw new UnsupportedOperationException("M0 占位"); }
}
