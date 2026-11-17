package com.spring.Service;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.spring.controller.BusinessException;
import com.spring.pojo.Book;
import com.spring.pojo.User;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class BorrowServiceImpl implements BorrowService {

    /** 每人最多可借数量 */
    private static final int MAX_BORROW_NUM = 5;

    @Autowired
    private BookService bookService;

    @Autowired
    private UserService userService;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean borrowBook(String userId, String bookId) {
        User user = userService.selectUser(userId);        // 用户不存在直接抛
        Book book = bookService.getBookById(bookId);       // 图书不存在直接抛

        int currentNum = user.getBorrowNum() == null ? 0 : user.getBorrowNum();
        if (currentNum + 1 > MAX_BORROW_NUM) {
            throw new BusinessException("借阅数量已达上限（每人最多 " + MAX_BORROW_NUM + " 本）");
        }
        if (book.getUserId() != null) {
            throw new BusinessException("该图书已被借出");
        }

        // 条件更新占位：只有 user_id 还是 null 才写得进去，防止并发双借
        boolean occupied = bookService.update(new LambdaUpdateWrapper<Book>()
                .eq(Book::getId, bookId)
                .isNull(Book::getUserId)
                .set(Book::getUserId, userId)
                .set(Book::isBorrowed, true));
        if (!occupied) {
            throw new BusinessException("该图书已被借出");
        }

        // 带上限条件的自增：数据库端完成，避免先读后写丢更新，也兜住并发超借
        boolean counted = userService.update(new LambdaUpdateWrapper<User>()
                .eq(User::getUserId, userId)
                .and(w -> w.lt(User::getBorrowNum, MAX_BORROW_NUM).or().isNull(User::getBorrowNum))
                .setSql("borrow_num = ifnull(borrow_num, 0) + 1"));
        if (!counted) {
            throw new BusinessException("借阅数量已达上限（每人最多 " + MAX_BORROW_NUM + " 本）");
        }

        return true;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean returnBook(String userId, String bookId) {
        userService.selectUser(userId);
        Book book = bookService.getBookById(bookId);

        if (book.getUserId() == null) {
            throw new BusinessException("该图书未被借出，无需归还");
        }
        if (!book.getUserId().equals(userId)) {
            throw new BusinessException("这本书不是该用户借的，不能由他归还");
        }

        boolean cleared = bookService.update(new LambdaUpdateWrapper<Book>()
                .eq(Book::getId, bookId)
                .eq(Book::getUserId, userId)
                .set(Book::isBorrowed, false)
                .setSql("user_id = null"));
        if (!cleared) {
            throw new BusinessException("归还失败，请重试");
        }

        userService.update(new LambdaUpdateWrapper<User>()
                .eq(User::getUserId, userId)
                .gt(User::getBorrowNum, 0)                       // 防负数
                .setSql("borrow_num = ifnull(borrow_num, 0) - 1"));

        return true;
    }

    @Override
    public List<Book> listBorrowedBooks(String userId) {
        userService.selectUser(userId);
        return bookService.lambdaQuery()
                .eq(Book::getUserId, userId)
                .list();
    }
}
