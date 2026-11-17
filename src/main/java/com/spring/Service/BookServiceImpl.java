package com.spring.Service;

import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.spring.controller.BusinessException;
import com.spring.mapper.BookMapper;
import com.spring.pojo.Book;
import org.springframework.stereotype.Service;

@Service
public class BookServiceImpl extends ServiceImpl<BookMapper, Book> implements BookService {

    @Override
    public Book getBookById(String id) {
        Book book = this.getById(id);
        if (book == null) {
            throw new BusinessException("该图书不存在");
        }
        return book;
    }

    @Override
    public boolean addBook(Book book) {
        // 新增：id已存在才报错（雪花id一般不会撞，主要是防重复提交）
        if (this.getById(book.getId()) != null) {
            throw new BusinessException("该图书已存在");
        }
        return this.save(book);
    }

    @Override
    public boolean removeBook(String id) {
        this.getBookById(id); // 复用上面的校验，不存在直接抛异常
        return this.removeById(id);
    }

    @Override
    public boolean updateBook(Book book) {
        this.getBookById(book.getId()); // 先查库，不存在抛异常
        return this.updateById(book);
    }
}
