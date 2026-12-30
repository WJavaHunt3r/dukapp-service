package com.ktk.dukappservice.data.join;

import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import jakarta.servlet.FilterChain;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class JoinDetectionFilterTest {
    private final JoinService service = mock(JoinService.class);
    private final JoinDetectionFilter filter = new JoinDetectionFilter(new JoinScheduler(service));
    private final FilterChain chain = mock(FilterChain.class);

    @Test
    void looksForTheWinnerAfterAChangingRequest() throws Exception {
        filter.doFilter(new MockHttpServletRequest("POST", "/api/transactionItems/items"), new MockHttpServletResponse(), chain);
        InOrder order = inOrder(chain, service);
        order.verify(chain).doFilter(any(), any());
        order.verify(service).detectWinner();
    }

    @Test
    void readingChangesNothing() throws Exception {
        filter.doFilter(new MockHttpServletRequest("GET", "/api/join"), new MockHttpServletResponse(), chain);
        verifyNoInteractions(service);
    }

    @Test
    void aProblemHereDoesNotFailTheRequest() {
        doThrow(new IllegalStateException("database gone")).when(service).detectWinner();
        assertThatCode(() -> filter.doFilter(new MockHttpServletRequest("POST", "/x"), new MockHttpServletResponse(), chain))
                .doesNotThrowAnyException();
    }
}
