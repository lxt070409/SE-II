package com.xilitai.task.controller;

import com.xilitai.common.web.ApiResponse;
import com.xilitai.common.web.AuthContext;
import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;
import com.xilitai.common.web.PageVO;
import com.xilitai.task.dto.TaskRequests;
import com.xilitai.task.service.AssignmentService;
import com.xilitai.task.service.TaskService;
import com.xilitai.task.vo.AssignmentVO;
import com.xilitai.task.vo.DocumentVO;
import com.xilitai.task.vo.ExtractVO;
import com.xilitai.task.vo.LabelConfigVO;
import com.xilitai.task.vo.TaskVO;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/tasks")
public class TaskController {

    private final TaskService taskService;
    private final AssignmentService assignmentService;

    public TaskController(TaskService taskService, AssignmentService assignmentService) {
        this.taskService = taskService;
        this.assignmentService = assignmentService;
    }

    @PostMapping
    public ApiResponse<TaskVO> create(@Valid @RequestBody TaskRequests.Create req, HttpServletRequest http) {
        Long operatorId = requireAdmin(http);
        return ApiResponse.ok(taskService.create(req, operatorId));
    }

    @GetMapping
    public ApiResponse<PageVO<TaskVO>> list(@RequestParam(required = false) String status,
                                            @RequestParam(required = false) String cause,
                                            @RequestParam(required = false) String keyword,
                                            @RequestParam(defaultValue = "1") Integer page,
                                            @RequestParam(defaultValue = "20") Integer size,
                                            HttpServletRequest http) {
        requireAdmin(http);
        return ApiResponse.ok(taskService.list(status, cause, keyword, page, size));
    }

    @GetMapping("/mine")
    public ApiResponse<PageVO<TaskVO>> listMine(@RequestParam(required = false) String status,
                                               @RequestParam(defaultValue = "1") Integer page,
                                               @RequestParam(defaultValue = "20") Integer size,
                                               HttpServletRequest http) {
        Long userId = AuthContext.requireUserId(http);
        return ApiResponse.ok(taskService.listMine(userId, status, page, size));
    }

    @GetMapping("/mine/documents")
    public ApiResponse<PageVO<DocumentVO>> listMyDocuments(@RequestParam(required = false) Long taskId,
                                                           @RequestParam(defaultValue = "1") Integer page,
                                                           @RequestParam(defaultValue = "20") Integer size,
                                                           HttpServletRequest http) {
        Long userId = AuthContext.requireUserId(http);
        return ApiResponse.ok(taskService.listMyDocuments(userId, taskId, page, size));
    }

    @GetMapping("/{taskId}")
    public ApiResponse<TaskVO> get(@PathVariable Long taskId, HttpServletRequest http) {
        requireAdmin(http);
        return ApiResponse.ok(taskService.get(taskId));
    }

    @PutMapping("/{taskId}")
    public ApiResponse<TaskVO> update(@PathVariable Long taskId,
                                     @Valid @RequestBody TaskRequests.Update req, HttpServletRequest http) {
        requireAdmin(http);
        return ApiResponse.ok(taskService.update(taskId, req));
    }

    @PostMapping(value = "/{taskId}/documents", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<DocumentVO> importDocument(@PathVariable Long taskId,
                                                  @RequestPart(value = "file", required = false) MultipartFile file,
                                                  @RequestParam(required = false) String caseNo,
                                                  @RequestParam(required = false) String cause,
                                                  @RequestParam(required = false) String court,
                                                  @RequestParam(required = false) String docVersion,
                                                  HttpServletRequest http) {
        Long operatorId = requireAdmin(http);
        return ApiResponse.ok(taskService.importFile(taskId, file, caseNo, cause, court, docVersion, operatorId));
    }

    @PostMapping(value = "/{taskId}/documents", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ApiResponse<DocumentVO> importText(@PathVariable Long taskId,
                                              @Valid @RequestBody TaskRequests.ImportText req,
                                              HttpServletRequest http) {
        Long operatorId = requireAdmin(http);
        return ApiResponse.ok(taskService.importText(taskId, req, operatorId));
    }

    @GetMapping("/{taskId}/documents")
    public ApiResponse<PageVO<DocumentVO>> listDocuments(@PathVariable Long taskId,
                                                         @RequestParam(required = false) String extractStatus,
                                                         @RequestParam(required = false) String keyword,
                                                         @RequestParam(defaultValue = "1") Integer page,
                                                         @RequestParam(defaultValue = "20") Integer size,
                                                         HttpServletRequest http) {
        requireAdmin(http);
        return ApiResponse.ok(taskService.listDocuments(taskId, extractStatus, keyword, page, size));
    }

    @GetMapping("/{taskId}/documents/{docId}/extract")
    public ApiResponse<ExtractVO> getExtract(@PathVariable Long taskId, @PathVariable Long docId,
                                             HttpServletRequest http) {
        requireAdmin(http);
        return ApiResponse.ok(taskService.getExtract(taskId, docId));
    }

    @PutMapping("/{taskId}/documents/{docId}/extract")
    public ApiResponse<ExtractVO> confirmExtract(@PathVariable Long taskId, @PathVariable Long docId,
                                                 @Valid @RequestBody TaskRequests.ExtractConfirm req,
                                                 HttpServletRequest http) {
        Long operatorId = requireAdmin(http);
        return ApiResponse.ok(taskService.confirmExtract(taskId, docId, req, operatorId));
    }

    @PostMapping("/{taskId}/documents/{docId}/claim")
    public ApiResponse<DocumentVO> claimDocument(@PathVariable Long taskId, @PathVariable Long docId,
                                                 HttpServletRequest http) {
        Long userId = AuthContext.requireUserId(http);
        return ApiResponse.ok(taskService.claimDocument(taskId, docId, userId));
    }

    @PostMapping("/{taskId}/publish")
    public ApiResponse<TaskVO> publish(@PathVariable Long taskId, HttpServletRequest http) {
        Long operatorId = requireAdmin(http);
        return ApiResponse.ok(taskService.publish(taskId, operatorId));
    }

    @GetMapping("/{taskId}/labels")
    public ApiResponse<LabelConfigVO> getLabels(@PathVariable Long taskId, HttpServletRequest http) {
        AuthContext.requireUserId(http);
        return ApiResponse.ok(taskService.getLabels(taskId));
    }

    @PutMapping("/{taskId}/labels")
    public ApiResponse<LabelConfigVO> setLabels(@PathVariable Long taskId,
                                                @Valid @RequestBody TaskRequests.LabelRequest req,
                                                HttpServletRequest http) {
        requireAdmin(http);
        return ApiResponse.ok(taskService.setLabels(taskId, req));
    }

    @GetMapping("/{taskId}/assignments")
    public ApiResponse<AssignmentVO.ListData> listAssignments(@PathVariable Long taskId,
                                                              @RequestParam(required = false) Long docId,
                                                              HttpServletRequest http) {
        requireAdmin(http);
        return ApiResponse.ok(new AssignmentVO.ListData(assignmentService.list(taskId, docId)));
    }

    @PostMapping("/{taskId}/assignments")
    public ApiResponse<AssignmentVO.Batch> assign(@PathVariable Long taskId,
                                                  @Valid @RequestBody TaskRequests.AssignmentBatch req,
                                                  HttpServletRequest http) {
        Long operatorId = requireAdmin(http);
        return ApiResponse.ok(assignmentService.assign(taskId, req, operatorId));
    }

    @PutMapping("/{taskId}/assignments/{assignmentId}")
    public ApiResponse<AssignmentVO> updateAssignment(@PathVariable Long taskId,
                                                      @PathVariable Long assignmentId,
                                                      @Valid @RequestBody TaskRequests.AssignmentUpdate req,
                                                      HttpServletRequest http) {
        Long operatorId = requireAdmin(http);
        return ApiResponse.ok(assignmentService.update(taskId, assignmentId, req, operatorId));
    }

    private static Long requireAdmin(HttpServletRequest request) {
        Long userId = AuthContext.requireUserId(request);
        if (!AuthContext.roles(request).contains("ADMIN")) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        return userId;
    }
}