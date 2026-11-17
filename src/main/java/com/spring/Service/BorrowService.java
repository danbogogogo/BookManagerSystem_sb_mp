package com.spring.Service;

import com.spring.pojo.Book;

import java.util.List;

public interface BorrowService {

    /** 借书：成功返回 true，失败抛 BusinessException */
    boolean borrowBook(String userId, String bookId);

    /** 还书 */
    boolean returnBook(String userId, String bookId);

    /** 查某用户当前借了哪些书 */
    List<Book> listBorrowedBooks(String userId);
}
