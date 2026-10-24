package com.ktk.dukappservice.mapper;

import com.ktk.dukappservice.data.users.User;
import com.ktk.dukappservice.dto.UserDto;
import org.junit.jupiter.api.Test;
import org.modelmapper.ModelMapper;

import static org.assertj.core.api.Assertions.assertThat;

class UserMapperMemberTest {
    private final UserMapper mapper = new UserMapper(new ModelMapper());

    private User user(boolean member) {
        User u = new User();
        u.setId(1L);
        u.setFirstname("A");
        u.setLastname("B");
        u.setUsername("ab");
        u.setMember(member);
        return u;
    }

    @Test
    void theMemberFlagReachesTheClient() {
        assertThat(mapper.entityToDto(user(true)).getMember()).isTrue();
        assertThat(mapper.entityToDto(user(false)).getMember()).isFalse();
    }

    @Test
    void theFlagIsOnlySetByUserManagersAndNotResetByRequestsWithoutIt() {
        User target = user(false);
        UserDto dto = mapper.entityToDto(target);
        dto.setMember(true);

        mapper.dtoToEntity(dto, target, false);
        assertThat(target.isMember()).as("a normal user can't set it").isFalse();

        mapper.dtoToEntity(dto, target, true);
        assertThat(target.isMember()).as("a user manager can").isTrue();

        dto.setMember(null);
        mapper.dtoToEntity(dto, target, true);
        assertThat(target.isMember()).as("a request without the field leaves it").isTrue();
    }
}
