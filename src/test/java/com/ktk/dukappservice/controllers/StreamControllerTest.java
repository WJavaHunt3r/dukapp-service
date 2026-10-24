package com.ktk.dukappservice.controllers;

import com.ktk.dukappservice.data.auditlog.AuditLogService;
import com.ktk.dukappservice.data.church.Church;
import com.ktk.dukappservice.data.users.User;
import com.ktk.dukappservice.data.users.UserService;
import com.ktk.dukappservice.dto.LiveStreamDto;
import com.ktk.dukappservice.service.stream.CloudflareStreamService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class StreamControllerTest {
    private final CloudflareStreamService streams = mock(CloudflareStreamService.class);
    private final UserService userService = mock(UserService.class);
    private final UserDetails details = mock(UserDetails.class);
    private StreamController controller;
    private final List<LiveStreamDto> onAir = List.of(new LiveStreamDto("uid", "Sunday", "hu", "https://hls", "https://iframe"));

    @BeforeEach
    void setUp() {
        controller = new StreamController(streams, mock(AuditLogService.class), userService);
        when(streams.live()).thenReturn(onAir);
    }

    private void signedInAs(Church church) {
        User user = new User();
        user.setId(1L);
        user.setChurch(church);
        when(userService.getCurrentUser(details)).thenReturn(user);
    }

    @Test
    void membersSeeWhatIsOnTheAir() {
        signedInAs(new Church());

        assertThat(controller.getLiveStreams(details).getBody()).isEqualTo(onAir);
    }

    @Test
    void usersWithoutAChurchGetAnEmptyListAndCloudflareIsNotAsked() {
        signedInAs(null);

        assertThat(controller.getLiveStreams(details).getBody()).isEmpty();
        verify(streams, never()).live();
    }
}
