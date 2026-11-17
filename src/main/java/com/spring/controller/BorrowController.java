package com.spring.controller;

import com.spring.Service.BorrowService;
import com.spring.dto.BorrowRequest;
import com.spring.pojo.Book;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Tag(name = "借阅管理")
@RestController
@RequestMapping("/borrow")
@Validated
public class BorrowController {

    @Autowired
    private BorrowService borrowService;

    @Operation(summary = "借书")
    @PostMapping
    public Result borrowBook(@RequestBody @Valid BorrowRequest request) {
        borrowService.borrowBook(request.getUserId(), request.getBookId());
        return Result.ok();     // 失败由 BusinessException + ExceptionAdvice 统一返回
    }

    @Operation(summary = "还书")
    @PostMapping("/return")
    public Result returnBook(@RequestBody @Valid BorrowRequest request) {
        borrowService.returnBook(request.getUserId(), request.getBookId());
        return Result.ok();
    }

    @Operation(summary = "查询某用户当前借阅的图书")
    @GetMapping("/user/{userId}")
    public Result<List<Book>> listByUser(@PathVariable String userId) {
        return Result.ok(borrowService.listBorrowedBooks(userId));
    }
}
