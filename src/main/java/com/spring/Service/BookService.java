package com.spring.Service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.spring.pojo.Book;

public interface BookService extends IService<Book> {
    Book getBookById(String id);
    boolean addBook(Book book);
    boolean removeBook(String id);
    boolean updateBook(Book book);
}
