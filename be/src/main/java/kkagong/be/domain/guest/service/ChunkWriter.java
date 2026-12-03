package kkagong.be.domain.guest.service;

import jakarta.transaction.Transactional;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import kkagong.be.domain.guest.dto.DailyFocusSaveSnapshot;
import kkagong.be.domain.guest.dto.FocusQueryJson;
import kkagong.be.domain.guest.entity.DailyFocus;
import kkagong.be.domain.guest.repository.DailyFocusRepository;
import kkagong.be.domain.guest.repository.GuestRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
@RequiredArgsConstructor
public class ChunkWriter {

  private final DailyFocusRepository dailyFocusRepository;
  private final GuestRepository guestRepository;
  private final ObjectMapper objectMapper;

  @Transactional
  public Optional<List<DailyFocusSaveSnapshot>> saveChunk(List<DailyFocusSaveSnapshot> snapshots) {

    List<Long> lockExistingGuests = snapshots.stream().map(v -> v.id().getGuestId()).distinct().toList();

    Set<Long> resultLockedGuests = guestRepository.lockExistingGuestIds(lockExistingGuests);

    if(resultLockedGuests.isEmpty()){
      return Optional.empty();
    }

    List<DailyFocusSaveSnapshot> result = snapshots
        .stream()
        .filter(v -> resultLockedGuests.contains(v.id().getGuestId()))
        .toList();

    List<FocusQueryJson> jsons = result
        .stream()
        .map(DailyFocusSaveSnapshot::queryRow)
        .toList();

    dailyFocusRepository.upsertAllDailyFocuses(objectMapper.writeValueAsString(jsons));
    return Optional.of(result);
  }


}
