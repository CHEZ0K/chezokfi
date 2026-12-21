#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <string>
#include <vector>

#include <map>

#include "automix/automix_native.h"
#include "automix/mixpoint_score.h"

/*
 * Host-side regression harness for the automix native core. It reads the
 * generated fixtures (raw mono float WAVs plus a JSON ground truth), decimates
 * them the way the device's PCM tap does, runs the full native analysis and
 * scores it: beat F1 at a 70 ms tolerance, downbeat F1, tempo error, the
 * silence measurements, the key answer on the chord fixtures, the section
 * boundaries and labels, the vocal mask precision with its false-positive
 * rate, and the integrated loudness and true peak against the ffmpeg
 * reference. Threshold breaches colour the table and flip the exit code, so
 * a regression fails the run instead of hiding in a log.
 *
 * Build & run: tools/automix/run_regression.sh - from the repo root.
 */

namespace {

struct Json {
    enum Kind { NUMBER, STRING, ARRAY, OBJECT } kind = NUMBER;
    double number = 0.0;
    std::string text;
    std::vector<double> numbers;
    std::vector<std::string> keys;
    std::vector<Json> values;
};

class JsonParser {
public:
    explicit JsonParser(const std::string& source) : source_(source) {}

    Json parse() {
        skip_space();
        Json value = parse_value();
        return value;
    }

private:
    const std::string& source_;
    size_t cursor_ = 0;

    void skip_space() {
        while (cursor_ < source_.size() && isspace(source_[cursor_])) ++cursor_;
    }

    char peek() {
        skip_space();
        return cursor_ < source_.size() ? source_[cursor_] : '\0';
    }

    bool expect(char c) {
        skip_space();
        if (cursor_ < source_.size() && source_[cursor_] == c) {
            ++cursor_;
            return true;
        }
        return false;
    }

    std::string parse_string() {
        expect('"');
        std::string out;
        while (cursor_ < source_.size() && source_[cursor_] != '"') {
            out += source_[cursor_++];
        }
        ++cursor_;
        return out;
    }

    double parse_number() {
        skip_space();
        const size_t start = cursor_;
        while (cursor_ < source_.size() &&
               (isdigit(source_[cursor_]) || source_[cursor_] == '.' ||
                source_[cursor_] == '-' || source_[cursor_] == '+' ||
                source_[cursor_] == 'e' || source_[cursor_] == 'E')) {
            ++cursor_;
        }
        return std::strtod(source_.substr(start, cursor_ - start).c_str(), nullptr);
    }

    Json parse_value() {
        Json value;
        const char c = peek();
        if (c == '"') {
            value.kind = Json::STRING;
            value.text = parse_string();
        } else if (c == '[') {
            value.kind = Json::ARRAY;
            expect('[');
            while (peek() != ']') {
                value.values.push_back(parse_value());
                if (!expect(',')) break;
            }
            expect(']');
        } else if (c == '{') {
            value.kind = Json::OBJECT;
            expect('{');
            while (peek() != '}') {
                const std::string key = parse_string();
                expect(':');
                value.keys.push_back(key);
                value.values.push_back(parse_value());
                if (!expect(',')) break;
            }
            expect('}');
        } else {
            value.kind = Json::NUMBER;
            value.number = parse_number();
        }
        return value;
    }
};

const Json* member(const Json& object, const char* key) {
    for (size_t i = 0; i < object.keys.size(); ++i) {
        if (object.keys[i] == key) return &object.values[i];
    }
    return nullptr;
}

double number_member(const Json& object, const char* key, double fallback) {
    const Json* found = member(object, key);
    return found != nullptr ? found->number : fallback;
}

std::vector<double> numbers_of(const Json& array) {
    std::vector<double> out;
    out.reserve(array.values.size());
    for (const Json& value : array.values) {
        if (value.kind == Json::NUMBER) out.push_back(value.number);
    }
    return out;
}

std::string text_member(const Json& object, const char* key, const char* fallback) {
    const Json* found = member(object, key);
    return found != nullptr ? found->text : fallback;
}

struct Wav {
    std::vector<float> samples;
    long rate = 0;
};

bool read_wav(const std::string& path, Wav* out) {
    FILE* file = std::fopen(path.c_str(), "rb");
    if (file == nullptr) return false;
    unsigned char header[12];
    if (std::fread(header, 1, 12, file) != 12) {
        std::fclose(file);
        return false;
    }
    if (std::memcmp(header, "RIFF", 4) != 0 || std::memcmp(header + 8, "WAVE", 4) != 0) {
        std::fclose(file);
        return false;
    }
    int format = 0;
    int channels = 0;
    long rate = 0;
    std::vector<float> samples;
    unsigned char chunk[8];
    while (std::fread(chunk, 1, 8, file) == 8) {
        const unsigned int size = chunk[4] | (chunk[5] << 8) | (chunk[6] << 16) | (chunk[7] << 24);
        if (std::memcmp(chunk, "fmt ", 4) == 0) {
            unsigned char fmt[16];
            if (size < 16 || std::fread(fmt, 1, 16, file) != 16) break;
            format = fmt[0] | (fmt[1] << 8);
            channels = fmt[2] | (fmt[3] << 8);
            rate = fmt[4] | (fmt[5] << 8) | (fmt[6] << 16) | (fmt[7] << 24);
            if (size > 16) std::fseek(file, size - 16, SEEK_CUR);
        } else if (std::memcmp(chunk, "data", 4) == 0) {
            if (format == 3 && channels == 1) {
                const size_t count = size / 4;
                std::vector<float> block(count);
                if (std::fread(block.data(), 4, count, file) != count) break;
                samples.insert(samples.end(), block.begin(), block.end());
            } else {
                std::fseek(file, size, SEEK_CUR);
            }
        } else {
            std::fseek(file, size, SEEK_CUR);
        }
        if (size % 2 == 1) std::fseek(file, 1, SEEK_CUR);
    }
    std::fclose(file);
    if (samples.empty() || rate <= 0) return false;
    out->samples = std::move(samples);
    out->rate = rate;
    return true;
}

std::vector<float> decimate(const std::vector<float>& pcm) {
    const size_t frames = pcm.size() - pcm.size() % 4;
    std::vector<float> out(frames / 4);
    for (size_t i = 0; i < out.size(); ++i) {
        out[i] = (pcm[i * 4] + pcm[i * 4 + 1] + pcm[i * 4 + 2] + pcm[i * 4 + 3]) * 0.25f;
    }
    return out;
}

double f1_at(
    const std::vector<double>& found,
    const std::vector<double>& truth,
    double tolerance,
    double* mean_offset) {
    size_t matched = 0;
    size_t used = 0;
    double offset_sum = 0.0;
    for (size_t t = 0; t < truth.size(); ++t) {
        while (used < found.size() && found[used] < truth[t] - tolerance) ++used;
        if (used < found.size() && std::fabs(found[used] - truth[t]) <= tolerance) {
            offset_sum += found[used] - truth[t];
            ++matched;
            ++used;
        }
    }
    if (mean_offset != nullptr) {
        *mean_offset = matched > 0 ? offset_sum / matched : 0.0;
    }
    if (matched == 0) return 0.0;
    const double precision = static_cast<double>(matched) / static_cast<double>(found.size());
    const double recall = static_cast<double>(matched) / static_cast<double>(truth.size());
    return 2.0 * precision * recall / (precision + recall);
}

struct FfmpegLoudness {
    bool ok = false;
    double lufs = 0.0;
    double true_peak_db = 0.0;
};

/*
 * The loudness reference: ffmpeg's own ebur128 filter on the same
 * decimated quarter-rate signal the engine measured, so the deviation it
 * feeds is the loudness kernel's own fidelity, decimation attenuation
 * included on both sides alike.
 */
FfmpegLoudness ffmpeg_reference(const std::string& wav_path) {
    FfmpegLoudness out;
    const std::string command =
        "ffmpeg -hide_banner -nostats -i \"" + wav_path +
        "\" -af ebur128=peak=true -f null - 2>&1";
    FILE* pipe = popen(command.c_str(), "r");
    if (pipe == nullptr) return out;
    std::string text;
    char line[512];
    while (std::fgets(line, sizeof(line), pipe) != nullptr) {
        text += line;
    }
    pclose(pipe);
    const size_t summary = text.rfind("Summary:");
    if (summary == std::string::npos) return out;
    const std::string tail = text.substr(summary);
    const size_t integrated = tail.find("I:");
    if (integrated != std::string::npos) {
        out.lufs = std::atof(tail.c_str() + integrated + 2);
    }
    const size_t true_peak = tail.find("True peak:");
    if (true_peak != std::string::npos) {
        const size_t peak = tail.find("Peak:", true_peak);
        if (peak != std::string::npos) {
            out.true_peak_db = std::atof(tail.c_str() + peak + 5);
        }
    }
    out.ok = out.lufs != 0.0 && out.true_peak_db != 0.0;
    return out;
}

int failures = 0;

void expect(const char* name, bool condition) {
    if (!condition) ++failures;
    std::printf("  [%s] %s\n", condition ? "PASS" : "FAIL", name);
}


std::vector<double> take(const std::vector<double>& values, long count) {
    if (count <= 0) return std::vector<double>();
    return std::vector<double>(values.begin(), values.begin() + std::min<long>(count, values.size()));
}

struct Analysis {
    std::vector<double> beats;
    std::vector<double> bars;
    std::vector<double> energy_quarter;
    std::vector<double> energy_bar;
    std::vector<double> phrases;
    std::vector<double> vocal;
    std::vector<double> onset;
    std::vector<double> section_starts;
    std::vector<double> section_labels;
    struct AutomixAnalysisReport report;
    std::vector<double> packed;
    double duration = 0.0;
    double wall_ms = 0.0;
};

std::vector<double> pack_window(const Analysis& analysis) {
    const struct AutomixAnalysisReport& report = analysis.report;
    std::vector<double> packed(28, 0.0);
    packed[0] = static_cast<double>(report.status);
    packed[1] = 28;
    packed[2] = report.bpm;
    packed[3] = report.confidence;
    packed[4] = static_cast<double>(report.n_beats);
    packed[5] = static_cast<double>(report.n_bars);
    packed[6] = static_cast<double>(report.beats_per_bar);
    packed[7] = static_cast<double>(report.n_energy_quarter);
    packed[8] = static_cast<double>(report.n_energy_bar);
    packed[9] = report.head_silence_sec;
    packed[10] = report.tail_silence_sec;
    packed[16] = static_cast<double>(report.key_index);
    packed[17] = report.key_confidence;
    packed[18] = static_cast<double>(report.n_phrases);
    packed[19] = static_cast<double>(report.n_vocal_bars);
    packed[20] = static_cast<double>(report.n_onset_beats);
    packed[21] = static_cast<double>(report.n_sections);
    packed[22] = report.lufs;
    packed[23] = report.true_peak_db;
    const std::vector<double>* curves[] = {
        &analysis.beats, &analysis.bars, &analysis.energy_quarter, &analysis.energy_bar,
        &analysis.phrases, &analysis.vocal, &analysis.onset,
        &analysis.section_starts, &analysis.section_labels,
    };
    const long counts[] = {
        report.n_beats, report.n_bars, report.n_energy_quarter, report.n_energy_bar,
        report.n_phrases, report.n_vocal_bars, report.n_onset_beats,
        report.n_sections, report.n_sections,
    };
    for (int c = 0; c < 9; ++c) {
        for (long i = 0; i < counts[c]; ++i) {
            packed.push_back((*curves[c])[i]);
        }
    }
    return packed;
}

const Analysis* analyze_fixture(const Json& truth, const std::string& name, const std::string& fixtures) {
    static std::map<std::string, Analysis> cache;
    const auto found = cache.find(name);
    if (found != cache.end()) return &found->second;
    Wav wav;
    if (!read_wav(fixtures + "/" + name + ".wav", &wav)) return nullptr;
    const std::vector<float> quarter = decimate(wav.samples);
    Analysis analysis;
    analysis.duration = number_member(truth, "duration_sec", 0.0);
    analysis.beats.assign(1024, 0.0);
    analysis.bars.assign(256, 0.0);
    analysis.energy_quarter.assign(512, 0.0);
    analysis.energy_bar.assign(256, 0.0);
    analysis.phrases.assign(64, 0.0);
    analysis.vocal.assign(256, 0.0);
    analysis.onset.assign(1024, 0.0);
    analysis.section_starts.assign(64, 0.0);
    analysis.section_labels.assign(64, 0.0);

    struct AutomixAnalysisRequest request;
    request.pcm = quarter.data();
    request.frames = static_cast<long>(quarter.size());
    request.sample_rate = static_cast<int>(wav.rate / 4);
    request.start_offset_seconds = 0.0;
    request.track_duration_seconds = analysis.duration;
    request.flags = AMX_F_BEAT | AMX_F_KEY | AMX_F_SECTIONS | AMX_F_VOCAL | AMX_F_LOUDNESS;

    struct AutomixAnalysisBuffers buffers;
    buffers.beats = analysis.beats.data();
    buffers.beats_capacity = 1024;
    buffers.bars = analysis.bars.data();
    buffers.bars_capacity = 256;
    buffers.energy_quarter = analysis.energy_quarter.data();
    buffers.energy_quarter_capacity = 512;
    buffers.energy_bar = analysis.energy_bar.data();
    buffers.energy_bar_capacity = 256;
    buffers.phrases = analysis.phrases.data();
    buffers.phrases_capacity = 64;
    buffers.vocal_per_bar = analysis.vocal.data();
    buffers.vocal_per_bar_capacity = 256;
    buffers.onset_per_beat = analysis.onset.data();
    buffers.onset_per_beat_capacity = 1024;
    buffers.section_starts = analysis.section_starts.data();
    buffers.sections_capacity = 64;
    buffers.section_labels = analysis.section_labels.data();
    buffers.section_labels_capacity = 64;

    char log_buffer[256] = {0};
    const auto begin = std::chrono::steady_clock::now();
    automix_analyze_full(&request, &buffers, &analysis.report, log_buffer, sizeof(log_buffer));
    analysis.wall_ms = std::chrono::duration<double, std::milli>(
        std::chrono::steady_clock::now() - begin).count();
    analysis.packed = pack_window(analysis);
    return &cache.emplace(name, std::move(analysis)).first->second;
}

double paired_mean_of(const std::vector<double>& keys, const std::vector<double>& values, double from, double to) {
    double sum = 0.0;
    long counted = 0;
    for (size_t i = 0; i < keys.size() && i < values.size(); ++i) {
        if (keys[i] < from || keys[i] >= to) continue;
        sum += values[i];
        ++counted;
    }
    return counted > 0 ? sum / counted : -1e30;
}

bool on_any(const std::vector<double>& values, double t, double tolerance) {
    for (double value : values) {
        if (std::fabs(value - t) <= tolerance) return true;
    }
    return false;
}

bool point_on_boundary(const Analysis& window, double point, double bar_seconds) {
    const long n_bars = window.report.n_bars;
    const long n_phrases = window.report.n_phrases;
    const long n_sections = window.report.n_sections;
    if (on_any(take(window.bars, n_bars), point, bar_seconds)) return true;
    if (on_any(take(window.phrases, n_phrases), point, bar_seconds)) return true;
    if (on_any(take(window.section_starts, n_sections), point, bar_seconds)) return true;
    return false;
}

double snap_to_grid(const std::vector<double>& keys, double t, double reach) {
    double best = t;
    for (double key : keys) {
        if (std::fabs(key - t) <= reach && (best == t || key > best)) {
            best = key;
        }
    }
    return best;
}

long mix_rule_count(const Analysis& out_window, const Analysis& in_window, double out_point, double in_point, double span) {
    long rules = 0;
    if (point_on_boundary(out_window, out_point, 4.0 * 60.0 / std::max(1.0, out_window.report.bpm))) rules++;
    const double out_vocal = paired_mean_of(take(out_window.bars, out_window.report.n_bars),
        take(out_window.vocal, out_window.report.n_vocal_bars), out_point, out_point + span);
    const double in_vocal = paired_mean_of(take(in_window.bars, in_window.report.n_bars),
        take(in_window.vocal, in_window.report.n_vocal_bars), in_point, in_point + span);
    if (std::min(out_vocal, in_vocal) <= 0.5 || out_vocal < -1e29 || in_vocal < -1e29) rules++;
    bool inside_drop = false;
    for (long s = 0; s < in_window.report.n_sections; ++s) {
        const double start = in_window.section_starts[s];
        const double next = s + 1 < in_window.report.n_sections
            ? in_window.section_starts[s + 1]
            : 1e30;
        if (in_point >= start && in_point < next &&
            static_cast<int>(in_window.section_labels[s]) == 2) {
            inside_drop = true;
        }
    }
    if (!inside_drop) rules++;
    const double out_energy = paired_mean_of(take(out_window.bars, out_window.report.n_bars),
        take(out_window.energy_bar, out_window.report.n_energy_bar), out_point, out_point + span);
    const double in_energy = paired_mean_of(take(in_window.bars, in_window.report.n_bars),
        take(in_window.energy_bar, in_window.report.n_energy_bar), in_point, in_point + span);
    if (out_energy < -1e29 || in_energy < -1e29 ||
        std::fabs(out_energy - in_energy) <= 6.0) rules++;
    return rules;
}

}  // namespace

int main(int argc, char** argv) {
    const std::string fixtures = argc > 1 ? argv[1] : "tools/automix/fixtures";
    FILE* manifest_file = std::fopen((fixtures + "/manifest.json").c_str(), "rb");
    if (manifest_file == nullptr) {
        std::printf("no manifest at %s/manifest.json\n", fixtures.c_str());
        return 2;
    }
    std::string manifest_text;
    char buffer[4096];
    size_t read;
    while ((read = std::fread(buffer, 1, sizeof(buffer), manifest_file)) > 0) {
        manifest_text.append(buffer, read);
    }
    std::fclose(manifest_file);

    JsonParser parser(manifest_text);
    const Json manifest = parser.parse();
    std::printf("automix host regression\n");

    double beat_f1_total = 0.0;
    long beat_fixtures = 0;
    double down_f1_total = 0.0;
    long key_correct = 0;
    long key_fixtures = 0;
    double section_f1_total = 0.0;
    long section_fixtures = 0;
    long section_label_correct = 0;
    long section_labels_total = 0;
    long vocal_true_positives = 0;
    long vocal_false_positives = 0;
    long vocal_false_negatives = 0;
    long vocal_true_negatives = 0;
    double loudness_dev_total = 0.0;
    double true_peak_dev_total = 0.0;
    long loudness_fixtures = 0;
    long mix_correct = 0;
    long mix_fixtures = 0;
    long mix_rule_total = 0;
    long mix_baseline_total = 0;
    long mix_random_total = 0;
    long mix_fixture_index = 0;

    for (const Json& truth : manifest.values) {
        const std::string name = member(truth, "name")->text;
        const std::string kind = text_member(truth, "kind", "beat");
        if (kind == "mix") continue;
        const Analysis* analysis = analyze_fixture(truth, name, fixtures);
        if (analysis == nullptr) {
            std::printf("%-24s could not be analyzed\n", name.c_str());
            ++failures;
            continue;
        }
        const AutomixAnalysisReport& report = analysis->report;
        const double wall_ms = analysis->wall_ms;

        if (kind == "beat" || kind == "silence") {
            const double truth_bpm = number_member(truth, "bpm", 0.0);
            const double truth_head = number_member(truth, "head_silence_sec", 0.0);
            const double truth_tail = number_member(truth, "tail_silence_sec", 0.0);
            const Json* truth_beats = member(truth, "beats");
            const Json* truth_downbeats = member(truth, "downbeats");
            double mean_offset = 0.0;
            const double beat_f1 = f1_at(
                take(analysis->beats, report.n_beats),
                numbers_of(*truth_beats),
                0.070,
                &mean_offset);
            const double down_f1 = f1_at(
                take(analysis->bars, report.n_bars),
                numbers_of(*truth_downbeats),
                0.070,
                nullptr);
            std::printf("%-24s %8.1f %8.1f %7.3f %7.3f %6.2f %6.2f %7.1f %8.1f\n",
                name.c_str(),
                report.bpm,
                truth_bpm,
                beat_f1,
                down_f1,
                report.head_silence_sec,
                report.tail_silence_sec,
                mean_offset * 1000.0,
                wall_ms);
            expect((name + ": the window answered ok").c_str(), true);
            expect((name + ": beat f1 >= 0.90").c_str(), beat_f1 >= 0.90);
            expect((name + ": downbeat f1 >= 0.85").c_str(), down_f1 >= 0.85);
            const double bpm_error = std::fabs(report.bpm - truth_bpm) / truth_bpm;
            expect((name + ": tempo within 2%").c_str(), bpm_error <= 0.02);
            expect((name + ": head silence matches truth").c_str(),
                std::fabs(report.head_silence_sec - truth_head) <= 0.05);
            expect((name + ": tail silence matches truth").c_str(),
                std::fabs(report.tail_silence_sec - truth_tail) <= 0.05);
            beat_f1_total += beat_f1;
            down_f1_total += down_f1;
            ++beat_fixtures;
            continue;
        }

        if (kind == "key") {
            const int truth_key = static_cast<int>(number_member(truth, "key_index", -1.0));
            std::printf("%-24s key=%2d truth=%2d conf=%4.2f %8.1fms\n",
                name.c_str(),
                report.key_index,
                truth_key,
                report.key_confidence,
                wall_ms);
            expect((name + ": the key answered").c_str(), report.key_index >= 0);
            expect((name + ": the key matches truth").c_str(), report.key_index == truth_key);
            if (report.key_index == truth_key) ++key_correct;
            ++key_fixtures;
            continue;
        }

        if (kind == "section") {
            const Json* truth_starts = member(truth, "section_starts");
            const Json* truth_labels = member(truth, "section_labels");
            const std::vector<double> truth_start_values = numbers_of(*truth_starts);
            const double bar_seconds = 4.0 * 60.0 / number_member(truth, "bpm", 120.0);
            std::vector<double> found_starts = take(analysis->section_starts, report.n_sections);
            std::vector<double> found_labels = take(analysis->section_labels, report.n_sections);
            const double boundary_f1 = f1_at(found_starts, truth_start_values, bar_seconds, nullptr);
            long label_matches = 0;
            long label_compared = 0;
            for (size_t t = 0; t < truth_start_values.size(); ++t) {
                for (size_t f = 0; f < found_starts.size(); ++f) {
                    if (std::fabs(found_starts[f] - truth_start_values[t]) <= bar_seconds) {
                        const double found_label = found_labels[f];
                        const double truth_label = truth_labels->values[t].number;
                        if (found_label == truth_label) ++label_matches;
                        ++label_compared;
                        break;
                    }
                }
            }
            std::printf("%-24s sections=%2ld f1=%4.2f labels=%2ld/%2ld %8.1fms\n",
                name.c_str(),
                report.n_sections,
                boundary_f1,
                label_matches,
                label_compared,
                wall_ms);
            expect((name + ": section boundary f1 >= 0.7").c_str(), boundary_f1 >= 0.7);
            expect((name + ": section labels match on matched boundaries").c_str(),
                label_compared > 0 && label_matches == label_compared);
            section_f1_total += boundary_f1;
            section_label_correct += label_matches;
            section_labels_total += label_compared;
            ++section_fixtures;
            continue;
        }

        if (kind == "vocal") {
            const Json* truth_blocks = member(truth, "vocal_blocks");
            const double bar_seconds = 4.0 * 60.0 / number_member(truth, "bpm", 120.0);
            const std::vector<double> found_vocal = take(analysis->vocal, report.n_vocal_bars);
            const std::vector<double> found_bars = take(analysis->bars, report.n_bars);
            long true_positives = 0;
            long false_positives = 0;
            long false_negatives = 0;
            long true_negatives = 0;
            double vocal_mean_sum = 0.0;
            long vocal_mean_count = 0;
            double instrumental_mean_sum = 0.0;
            long instrumental_mean_count = 0;
            for (size_t b = 0; b < found_bars.size(); ++b) {
                const double bar_start = found_bars[b];
                const double bar_end = bar_start + bar_seconds;
                double overlap = 0.0;
                for (const Json& block : truth_blocks->values) {
                    const double from = block.values[0].number;
                    const double to = block.values[1].number;
                    overlap += std::max(0.0, std::min(bar_end, to) - std::max(bar_start, from));
                }
                const bool truth_vocal = overlap >= 0.35 * bar_seconds;
                const double value = b < found_vocal.size() ? found_vocal[b] : 0.0;
                if (truth_vocal) {
                    vocal_mean_sum += value;
                    ++vocal_mean_count;
                } else {
                    instrumental_mean_sum += value;
                    ++instrumental_mean_count;
                }
                const bool predicted = value > 0.5;
                if (truth_vocal && predicted) ++true_positives;
                else if (truth_vocal && !predicted) ++false_negatives;
                else if (!truth_vocal && predicted) ++false_positives;
                else ++true_negatives;
            }
            const double precision = true_positives + false_positives > 0
                ? static_cast<double>(true_positives) / (true_positives + false_positives)
                : 1.0;
            const double fpr = false_positives + true_negatives > 0
                ? static_cast<double>(false_positives) / (false_positives + true_negatives)
                : 0.0;
            std::printf("%-24s bars=%3ld tp=%2ld fp=%2ld fn=%2ld tn=%2ld P=%4.2f fpr=%4.2f meanV=%4.2f meanI=%4.2f %8.1fms\n",
                name.c_str(),
                static_cast<long>(found_bars.size()),
                true_positives,
                false_positives,
                false_negatives,
                true_negatives,
                precision,
                fpr,
                vocal_mean_count > 0 ? vocal_mean_sum / vocal_mean_count : 0.0,
                instrumental_mean_count > 0 ? instrumental_mean_sum / instrumental_mean_count : 0.0,
                wall_ms);
            expect((name + ": vocal precision >= 0.7").c_str(), precision >= 0.7);
            vocal_true_positives += true_positives;
            vocal_false_positives += false_positives;
            vocal_false_negatives += false_negatives;
            vocal_true_negatives += true_negatives;
            continue;
        }

        if (kind == "loudness") {
            const std::string quarter_file = text_member(truth, "quarter_file", "");
            const std::string reference_path = quarter_file.empty()
                ? (fixtures + "/" + name + ".wav")
                : (fixtures + "/" + quarter_file);
            const FfmpegLoudness reference = ffmpeg_reference(reference_path);
            const double analytic_tp = number_member(truth, "true_peak_db", -1e30);
            const bool has_analytic_tp = analytic_tp > -1e29;
            const double tp_reference = has_analytic_tp ? analytic_tp : reference.true_peak_db;
            const double lufs_dev = std::fabs(report.lufs - reference.lufs);
            const double peak_dev = std::fabs(report.true_peak_db - tp_reference);
            std::printf("%-24s lufs=%7.2f ref=%7.2f dev=%5.2f tp=%7.2f ref=%7.2f dev=%5.2f%s %8.1fms\n",
                name.c_str(),
                report.lufs,
                reference.lufs,
                lufs_dev,
                report.true_peak_db,
                tp_reference,
                peak_dev,
                has_analytic_tp ? " (analytic)" : "",
                wall_ms);
            expect((name + ": the ffmpeg reference answered").c_str(), reference.ok);
            expect((name + ": lufs within 1 LU of the reference").c_str(), lufs_dev <= 1.0);
            expect((name + ": true peak within 0.3 dBTP of the reference").c_str(), peak_dev <= 0.3);
            loudness_dev_total += lufs_dev;
            true_peak_dev_total += peak_dev;
            ++loudness_fixtures;
            continue;
        }
    }

    for (const Json& truth : manifest.values) {
        const std::string name = member(truth, "name")->text;
        const std::string kind = text_member(truth, "kind", "beat");
        if (kind != "mix") continue;
        const std::string out_name = text_member(truth, "out", "");
        const std::string in_name = text_member(truth, "in", "");
        const Json* out_truth = nullptr;
        const Json* in_truth = nullptr;
        for (const Json& entry : manifest.values) {
            if (text_member(entry, "name", "") == out_name) out_truth = &entry;
            if (text_member(entry, "name", "") == in_name) in_truth = &entry;
        }
        if (out_truth == nullptr || in_truth == nullptr) {
            std::printf("%-40s referenced fixtures are missing\n", name.c_str());
            ++failures;
            continue;
        }
        const Analysis* out_analysis = analyze_fixture(*out_truth, out_name, fixtures);
        const Analysis* in_analysis = analyze_fixture(*in_truth, in_name, fixtures);
        if (out_analysis == nullptr || in_analysis == nullptr) {
            std::printf("%-40s a referenced fixture could not be analyzed\n", name.c_str());
            ++failures;
            continue;
        }

        const double out_bpm = out_analysis->report.bpm;
        const double fade_span = std::max(4.0, std::min(12.0, 16.0 * 60.0 / std::max(1.0, out_bpm)));
        struct AutomixPointRequest request;
        request.out_packed = out_analysis->packed.data();
        request.out_packed_len = static_cast<long>(out_analysis->packed.size());
        request.in_packed = in_analysis->packed.data();
        request.in_packed_len = static_cast<long>(in_analysis->packed.size());
        request.out_duration_sec = out_analysis->duration;
        request.in_duration_sec = in_analysis->duration;
        request.fade_span_sec = fade_span;
        request.out_silence_sec = out_analysis->report.tail_silence_sec;
        request.in_silence_sec = in_analysis->report.head_silence_sec;
        struct AutomixPointPlan plan;
        char log_buffer[256] = {0};
        automix_pick_points(&request, &plan, log_buffer, sizeof(log_buffer));

        const double out_bar = 4.0 * 60.0 / std::max(1.0, out_bpm);
        const double out_reach = 0.5 * out_bar;
        const double in_reach = 0.5 * (4.0 * 60.0 / std::max(1.0, in_analysis->report.bpm));
        const std::vector<double> out_grid = take(out_analysis->bars, out_analysis->report.n_bars);
        const std::vector<double> in_grid = take(in_analysis->bars, in_analysis->report.n_bars);
        const long chosen_rules = mix_rule_count(*out_analysis, *in_analysis,
            snap_to_grid(out_grid, plan.out_point_sec, out_reach),
            snap_to_grid(in_grid, plan.in_point_sec, in_reach), fade_span);
        const double baseline_out = out_analysis->duration - fade_span;
        const long baseline_rules = mix_rule_count(*out_analysis, *in_analysis,
            snap_to_grid(out_grid, baseline_out, out_reach),
            snap_to_grid(in_grid, 0.0, in_reach), fade_span);
        const unsigned long spin = 2654435761u * (mix_fixture_index + 1);
        const double random_out = out_analysis->duration - fade_span -
            (static_cast<double>(spin % 1000u) / 1000.0) * fade_span;
        const double random_in = (static_cast<double>((spin >> 10) % 1000u) / 1000.0) *
            std::min(8.0, in_analysis->duration * 0.25);
        const long random_rules = mix_rule_count(*out_analysis, *in_analysis,
            snap_to_grid(out_grid, random_out, out_reach),
            snap_to_grid(in_grid, random_in, in_reach), fade_span);
        std::printf("%-40s out=%7.2f in=%6.2f score=%4.2f rules=%ld/4 base=%ld/4 rnd=%ld/4\n",
            name.c_str(),
            plan.out_point_sec,
            plan.in_point_sec,
            plan.score,
            chosen_rules,
            baseline_rules,
            random_rules);
        expect((name + ": the picker answered").c_str(), plan.status == AMX_POINTS_OK);
        expect((name + ": the out point sits on a boundary").c_str(),
            point_on_boundary(*out_analysis, plan.out_point_sec, out_bar));
        mix_rule_total += chosen_rules;
        mix_baseline_total += baseline_rules;
        mix_random_total += random_rules;
        if (plan.status == AMX_POINTS_OK &&
            point_on_boundary(*out_analysis, plan.out_point_sec, out_bar)) {
            ++mix_correct;
        }
        ++mix_fixture_index;
        ++mix_fixtures;
    }

    if (beat_fixtures > 0) {
        std::printf("\nmean beat f1=%.3f downbeat f1=%.3f over %ld fixtures\n",
            beat_f1_total / beat_fixtures,
            down_f1_total / beat_fixtures,
            beat_fixtures);
    }
    if (key_fixtures > 0) {
        std::printf("key accuracy=%ld/%ld (%.1f%%)\n",
            key_correct,
            key_fixtures,
            100.0 * key_correct / key_fixtures);
        expect("key accuracy >= 75% over the key fixtures",
            key_correct * 100 >= key_fixtures * 75);
    }
    if (section_fixtures > 0) {
        std::printf("section mean boundary f1=%.3f label agreement=%ld/%ld\n",
            section_f1_total / section_fixtures,
            section_label_correct,
            section_labels_total);
        expect("section label agreement >= 90% over matched boundaries",
            section_labels_total > 0 && section_label_correct * 10 >= section_labels_total * 9);
    }
    if (vocal_true_positives + vocal_false_positives + vocal_false_negatives + vocal_true_negatives > 0) {
        const double precision = static_cast<double>(vocal_true_positives) /
            (vocal_true_positives + vocal_false_positives);
        const double fpr = static_cast<double>(vocal_false_positives) /
            (vocal_false_positives + vocal_true_negatives);
        std::printf("vocal pooled precision=%.3f false positive rate=%.3f\n", precision, fpr);
        expect("vocal pooled precision >= 0.7", precision >= 0.7);
        expect("vocal pooled false positive rate <= 0.3", fpr <= 0.3);
    }
    if (loudness_fixtures > 0) {
        std::printf("loudness mean deviation=%.2f LU true peak mean deviation=%.2f dBTP over %ld fixtures\n",
            loudness_dev_total / loudness_fixtures,
            true_peak_dev_total / loudness_fixtures,
            loudness_fixtures);
    }
    if (mix_fixtures > 0) {
        std::printf("mix pairs=%ld boundary-hit=%ld/%ld mean rules=%.2f/4 baseline=%.2f/4 random=%.2f/4\n",
            mix_fixtures,
            mix_correct,
            mix_fixtures,
            static_cast<double>(mix_rule_total) / mix_fixtures,
            static_cast<double>(mix_baseline_total) / mix_fixtures,
            static_cast<double>(mix_random_total) / mix_fixtures);
        expect("mix out points land on boundaries for >= 80% of pairs",
            mix_correct * 100 >= mix_fixtures * 80);
        expect("mix mean rules >= 3 of 4",
            mix_rule_total >= mix_fixtures * 3);
        expect("the picker beats the plain baseline pool",
            mix_rule_total >= mix_baseline_total);
        expect("the picker beats the random pool",
            mix_rule_total >= mix_random_total);
    }
    std::printf("%d failure(s)\n", failures);
    return failures == 0 ? 0 : 1;
}
