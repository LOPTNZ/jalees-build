import XCTest
@testable import Wird

/// Read-aloud highlight timing: the starts of sentences are found from the pauses in synthetic audio with known
/// silences, even when the speech does not follow the letters' proportions.
final class VoiceAlignTests: XCTestCase {
    private let rate = 24_000.0

    /// Builds audio from (seconds, speaking?) parts: a tone while speaking (with a slow wobble in loudness), zeros otherwise.
    private func audio(_ parts: [(Double, Bool)]) -> [Int16] {
        var out: [Int16] = []
        for (secs, speaking) in parts {
            let n = Int(secs * rate)
            for i in 0..<n {
                if speaking {
                    let t = Double(i) / rate
                    out.append(Int16(9_000 * sin(2 * .pi * 220 * t) * (0.7 + 0.3 * sin(2 * .pi * 3 * t))))
                } else { out.append(0) }
            }
        }
        return out
    }

    private func env(_ s: [Int16]) -> [Float] {
        var e = VoiceAlign.Envelope(rate: rate)
        e.add(s)
        return e.values
    }

    func testFindsTheSilences() {
        let s = audio([(0.3, false), (1.0, true), (0.4, false), (1.0, true), (0.15, false), (1.0, true), (0.3, false)])
        let sil = VoiceAlign.silences(env(s), minGap: 0.25)
        XCTAssertEqual(sil.count, 3)   // the 0.15 s breath is shorter than the gap asked for
        XCTAssertEqual(sil[1].start, 1.3, accuracy: 0.03)
        XCTAssertEqual(sil[1].end, 1.7, accuracy: 0.03)
        let fine = VoiceAlign.silences(env(s), minGap: 0.1)
        XCTAssertEqual(fine.count, 4)
    }

    /// Sentence 3 holds a number the voice reads slowly, so the letters' shares are wrong; a breath inside sentence 2
    /// must not be taken for a boundary.
    func testSentenceStartsFollowThePausesNotTheLetters() {
        // truth: lead 0.3 s of quiet, then segments of 2.0, 4.0, 1.5, 3.0 s with 0.45 s pauses between them
        let lens = [2.0, 4.0, 1.5, 3.0]
        let weights = [24.0, 60.0, 60.0, 20.0]      // the third looks longer than it is spoken, the fourth shorter
        var parts: [(Double, Bool)] = [(0.3, false)]
        var truth: [Double] = []
        var t = 0.3
        for (i, l) in lens.enumerated() {
            truth.append(t)
            if i == 1 { parts += [(l / 2, true), (0.16, false), (l / 2, true)]; t += l + 0.16 }
            else { parts.append((l, true)); t += l }
            if i < lens.count - 1 { parts.append((0.45, false)); t += 0.45 }
        }
        parts.append((0.3, false))
        let s = audio(parts)
        let duration = Double(s.count) / rate
        let got = VoiceAlign.times(env: env(s), duration: duration, weights: weights, strengths: [0.4, 0.25, 0.25])
        XCTAssertEqual(got.count, 4)
        for (g, w) in zip(got, truth) {
            // each start falls in the quiet right before the sentence (never later than it, never earlier than the pause began)
            XCTAssertLessThanOrEqual(g, w + 0.03)
            XCTAssertGreaterThan(g, w - 0.5)
        }
        // the old guess: letters' shares of the whole length is far off for the sentences with the odd weights
        let guess = VoiceAlign.proportional(duration: duration, weights: weights)
        XCTAssertGreaterThan(abs(guess[3] - truth[3]), 0.5)
        XCTAssertLessThan(abs(got[3] - truth[3]), 0.2)
    }

    func testWithTooFewPausesItFallsBackToTheShares() {
        let s = audio([(5.0, true)])
        let d = Double(s.count) / rate
        let got = VoiceAlign.times(env: env(s), duration: d, weights: [10, 10], strengths: [0.25])
        XCTAssertEqual(got, [0, d / 2])
    }

    func testWeightsCountDigitsLongerThanLetters() {
        XCTAssertGreaterThan(VoiceAlign.weight("1500", endsParagraph: false), VoiceAlign.weight("abcd", endsParagraph: false))
        XCTAssertGreaterThan(VoiceAlign.weight("مرحبا", endsParagraph: true), VoiceAlign.weight("مرحبا", endsParagraph: false))
    }
}
