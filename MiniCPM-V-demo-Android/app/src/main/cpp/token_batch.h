#pragma once

#include <vector>

#include "llama.h"

// The Android runtime decodes one sequence of tokens at a time. Own the
// arrays separately so any allocation failure unwinds a partial batch safely.
class TokenBatch {
public:
    explicit TokenBatch(int capacity)
        : tokens_(capacity), positions_(capacity), sequence_counts_(capacity),
          sequence_ids_(capacity), sequence_rows_(capacity), logits_(capacity) {
        for (int i = 0; i < capacity; ++i) {
            sequence_rows_[i] = &sequence_ids_[i];
        }
        batch_ = {0, tokens_.data(), nullptr, positions_.data(), sequence_counts_.data(),
                  sequence_rows_.data(), logits_.data()};
    }

    TokenBatch(const TokenBatch &) = delete;
    TokenBatch &operator=(const TokenBatch &) = delete;

    llama_batch &view() { return batch_; }

private:
    std::vector<llama_token> tokens_;
    std::vector<llama_pos> positions_;
    std::vector<int32_t> sequence_counts_;
    std::vector<llama_seq_id> sequence_ids_;
    std::vector<llama_seq_id *> sequence_rows_;
    std::vector<int8_t> logits_;
    llama_batch batch_{};
};
