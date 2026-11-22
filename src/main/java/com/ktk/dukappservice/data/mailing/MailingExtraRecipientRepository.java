package com.ktk.dukappservice.data.mailing;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;

@Repository
public interface MailingExtraRecipientRepository extends JpaRepository<MailingExtraRecipient, Long> {

    List<MailingExtraRecipient> findAllByOrderByEmailAsc();

    List<MailingExtraRecipient> findByEmailIn(Collection<String> emails);
}
