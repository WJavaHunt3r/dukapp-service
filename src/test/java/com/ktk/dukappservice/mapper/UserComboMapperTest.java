package com.ktk.dukappservice.mapper;

import com.ktk.dukappservice.data.church.Church;
import com.ktk.dukappservice.data.users.User;
import org.junit.jupiter.api.Test;
import org.modelmapper.ModelMapper;

import static org.assertj.core.api.Assertions.assertThat;

class UserComboMapperTest {
    private final UserComboMapper mapper = new UserComboMapper(new ModelMapper());

    private User user(Church church) {
        User u = new User();
        u.setId(1L);
        u.setFirstname("A");
        u.setLastname("B");
        u.setChurch(church);
        return u;
    }

    @Test
    void aUserWithoutAChurchHasAnEmptyChurchName() {
        assertThat(mapper.entityToDto(user(null)).getChurchName()).isEmpty();
    }

    @Test
    void theChurchNameIsCopied() {
        Church church = new Church();
        church.setChurchName("Budapest");

        assertThat(mapper.entityToDto(user(church)).getChurchName()).isEqualTo("Budapest");
    }
}
