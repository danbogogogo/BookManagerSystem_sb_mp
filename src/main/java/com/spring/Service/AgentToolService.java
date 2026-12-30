package com.spring.Service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.spring.dto.BookCandidateDTO;
import com.spring.pojo.Book;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.List;

/**
 * 提供给学习规划 Agent 调用的只读工具集。
 * 所有返回均转为精简的 BookCandidateDTO，不暴露借阅人 userId 等隐私。
 */
@Service
public class AgentToolService {

    /** 粗召回最大返回条数，避免把整张表塞给大模型 */
    private static final int MAX_CANDIDATES = 20;

    /** 关键词最大长度，防止模型传入过长文本 */
    private static final int MAX_KEYWORD_LENGTH = 50;

    @Autowired
    private BookService bookService;

    @Autowired
    private BorrowService borrowService;

    /**
     * 工具 1：按关键词粗召回馆藏图书（最多返回 20 本）。
     *
     * 规则：
     * 1. keyword 必须非空；为空或空白直接返回空列表（避免全库捞取干扰追问分支）。
     * 2. 超出 50 字时截断；按空格/逗号拆出最多 4 个词，命中书名/分类/标签/简介即可。
     * 3. 在馆可借优先（borrowed=false 排前面）。
     */
    public List<BookCandidateDTO> searchBooks(String keyword) {
        if (keyword == null || keyword.isBlank()) {
            return List.of();
        }

        String normalized = keyword.trim();
        if (normalized.length() > MAX_KEYWORD_LENGTH) {
            normalized = normalized.substring(0, MAX_KEYWORD_LENGTH);
        }

        List<String> terms = Arrays.stream(normalized.split("[\\s,，]+"))
                .filter(s -> !s.isBlank())
                .limit(4)
                .toList();
        if (terms.isEmpty()) {
            return List.of();
        }

        LambdaQueryWrapper<Book> wrapper = new LambdaQueryWrapper<>();
        wrapper.and(outer -> {
            for (int i = 0; i < terms.size(); i++) {
                String term = terms.get(i);
                if (i > 0) {
                    outer.or();
                }
                outer.nested(w -> w
                        .like(Book::getName, term)
                        .or().like(Book::getVariety, term)
                        .or().like(Book::getTags, term)
                        .or().like(Book::getDescription, term)
                );
            }
        });

        wrapper.orderByAsc(Book::isBorrowed)
                .last("LIMIT " + MAX_CANDIDATES);

        return bookService.list(wrapper).stream()
                .map(BookCandidateDTO::from)
                .toList();
    }

    /**
     * 工具 2：查询指定用户当前借阅的图书（仅作个性化背景参考，不进入推荐白名单）。
     *
     * @param userId 必须由服务端从 Sa-Token 主线程获取并传入，绝不由大模型填写
     */
    public List<BookCandidateDTO> listMyBorrowings(String userId) {
        if (userId == null || userId.isBlank()) {
            return List.of();
        }
        return borrowService.listBorrowedBooks(userId).stream()
                .map(BookCandidateDTO::from)
                .toList();
    }
}
