package com.spring.controller;


import cn.dev33.satoken.annotation.SaCheckRole;
import com.spring.Service.AgentToolService;
import com.spring.Service.BookService;
import com.spring.dto.BookCandidateDTO;
import com.spring.pojo.Book;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Tag(name = "图书管理")
@RestController
@RequestMapping("/book")
@Validated
public class BookController {
    //con不用抛异常,异常全部让service抛出

    @Autowired
    private BookService bookService;

    @Autowired
    private AgentToolService agentToolService;


     @SaCheckRole("admin")
    @Operation(summary = "新增图书")
    @PostMapping
    public Result  addBook(@RequestBody @Valid Book book) {
        bookService.addBook(book);
        return Result.ok(book.getId());

    }
    @SaCheckRole("admin")
    @Operation(summary = "删除图书")
    @DeleteMapping
    public Result deleteBook(@RequestParam @NotBlank(message = "id不能为空") String id) {
        bookService.removeBook(id);
            return Result.ok();

    }
    @SaCheckRole("admin")
    @Operation(summary = "修改图书")
    @PutMapping
    public Result updateBook(@RequestBody @Valid Book book) {
        bookService.updateBook(book);
            return Result.ok();

    }
//还没实现比如用户也有删除/修改权限但是范围跟admin不一样的时候怎么操作
    @Operation(summary = "根据ID查询图书")
    @GetMapping("/{id}")
    public Result<Book> getBookById(@PathVariable @NotBlank(message = "id不能为空") String id) {
        return Result.ok(bookService.getBookById(id));   // service 内不存在会抛异常
    }

    @Operation(summary = "查询图书列表")
    @GetMapping("/list")
    public Result<List<Book>> list() {
        return Result.ok(bookService.list());
    }

    @Operation(summary = "按关键词粗召回图书（最多20本，供调试/Agent使用）")
    @GetMapping("/search")
    public Result<List<BookCandidateDTO>> search(@RequestParam(required = false) String keyword) {
        return Result.ok(agentToolService.searchBooks(keyword));
    }

}
