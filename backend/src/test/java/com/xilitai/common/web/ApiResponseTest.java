package com.xilitai.common.web;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;

class ApiResponseTest {

    @Test
    void okWrapsDataWithZeroCode() {
        ApiResponse<String> response = ApiResponse.ok("data");

        assertThat(response.code()).isZero();
        assertThat(response.message()).isEqualTo("成功");
        assertThat(response.data()).isEqualTo("data");
    }

    @Test
    void failKeepsBusinessCodeAndHttpStatus() {
        ApiResponse<Void> response = ApiResponse.fail(ErrorCode.TASK_NOT_FOUND);

        assertThat(response.code()).isEqualTo(2001);
        assertThat(response.message()).isEqualTo("任务不存在");
        assertThat(response.data()).isNull();
        assertThat(ErrorCode.TASK_NOT_FOUND.getHttpStatus()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void pageVoNormalizesEmptyItems() {
        PageVO<String> page = new PageVO<>(null, 0, 0, 0);

        assertThat(page.items()).isEmpty();
        assertThat(page.page()).isEqualTo(1);
        assertThat(page.size()).isEqualTo(20);
    }
}
