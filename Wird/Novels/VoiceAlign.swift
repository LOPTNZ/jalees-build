import Foundation
import AVFoundation

/// Where each sentence starts inside Gemini's audio. The speech comes without word timings, so the old guess (the
/// letters' share of the length) drifted wherever the voice paused longer or read numbers and Latin words differently.
/// Here the audio itself is listened to: the quiet gaps in it (short-time energy) are found, and the sentence
/// boundaries are matched to them in order with a dynamic program that uses the letters' weights only as a prior
/// (how long each sentence should take). Pure and without UIKit, so it is tested on synthetic audio.
enum VoiceAlign {
    struct Silence: Equatable {
        var start: Double, end: Double
        var length: Double { end - start }
        var center: Double { (start + end) / 2 }
    }

    /// 10 ms of audio per frame
    static let frame = 0.01

    // MARK: listening

    /// The loudness (RMS) of each 10 ms of audio, fed in pieces.
    struct Envelope {
        let perFrame: Int
        private(set) var values: [Float] = []
        private var acc: Double = 0
        private var n = 0
        init(rate: Double) { perFrame = max(1, Int((rate * frame).rounded())) }
        mutating func add(_ p: UnsafePointer<Float>, count: Int) {
            for i in 0..<count {
                let v = Double(p[i])
                acc += v * v
                n += 1
                if n == perFrame { values.append(Float((acc / Double(n)).squareRoot())); acc = 0; n = 0 }
            }
        }
        mutating func add(_ s: [Int16]) {
            for x in s {
                let v = Double(x) / 32768
                acc += v * v
                n += 1
                if n == perFrame { values.append(Float((acc / Double(n)).squareRoot())); acc = 0; n = 0 }
            }
        }
    }

    /// The quiet stretches of at least `minGap` seconds. What counts as quiet is relative to how loud the speech is.
    static func silences(_ env: [Float], minGap: Double) -> [Silence] {
        guard !env.isEmpty else { return [] }
        let sorted = env.sorted()
        let loud = Double(sorted[min(sorted.count - 1, sorted.count * 9 / 10)])
        let limit = Float(max(loud * 0.06, 0.0008))
        var out: [Silence] = []
        var from: Int?
        for (i, v) in env.enumerated() {
            if v < limit { if from == nil { from = i } }
            else if let f = from {
                if Double(i - f) * frame >= minGap { out.append(Silence(start: Double(f) * frame, end: Double(i) * frame)) }
                from = nil
            }
        }
        if let f = from, Double(env.count - f) * frame >= minGap { out.append(Silence(start: Double(f) * frame, end: Double(env.count) * frame)) }
        return out
    }

    // MARK: matching

    /// The start time of each segment (the chapter's name, then each sentence) in the audio, in seconds.
    /// `weights` are how long each segment should take relative to the others (by its letters); `strengths[k]` is how
    /// long a pause is expected between segment k and k + 1 (a paragraph more than a sentence, a comma least).
    /// `duration` is the audio's length. Returns nil when it can't tell (too few pauses), so the caller falls back
    /// to `proportional`.
    static func align(silences all: [Silence], duration: Double, weights: [Double], strengths: [Double]) -> [Double]? {
        let n = weights.count
        guard n > 0, duration > 0 else { return nil }
        var inner = all
        var onset = 0.0, offset = duration
        if let f = inner.first, f.start <= 0.02 { onset = f.end; inner.removeFirst() }
        if let l = inner.last, l.end >= duration - 0.02 { offset = l.start; inner.removeLast() }
        if n == 1 { return [onset] }
        let B = n - 1, m = inner.count
        guard m >= B, offset > onset else { return nil }
        let total = max(1, weights.reduce(0, +))
        let k = (offset - onset) / total        // seconds per unit of weight, on average
        let sigma = 0.4
        func seg(_ from: Double, _ to: Double, _ i: Int) -> Double {
            let a = max(0.05, to - from), e = max(0.05, weights[i] * k)
            let r = log(a / e)
            return r * r / (2 * sigma * sigma)
        }
        func sil(_ j: Int, _ i: Int) -> Double {
            let l = inner[j].length, want = max(0.08, i < strengths.count ? strengths[i] : 0.25)
            return 1.5 * max(0, 1 - l / want) - 2.0 * min(l, 0.6)
        }
        let inf = Double.greatestFiniteMagnitude
        var f = [[Double]](repeating: [Double](repeating: inf, count: m), count: B)
        var back = [[Int]](repeating: [Int](repeating: -1, count: m), count: B)
        for j in 0..<m { f[0][j] = seg(onset, inner[j].center, 0) + sil(j, 0) }
        if B > 1 {
            for i in 1..<B {
                for j in i..<m {
                    var best = inf, arg = -1
                    for p in (i - 1)..<j where f[i - 1][p] < inf {
                        let c = f[i - 1][p] + seg(inner[p].center, inner[j].center, i)
                        if c < best { best = c; arg = p }
                    }
                    if arg >= 0 { f[i][j] = best + sil(j, i); back[i][j] = arg }
                }
            }
        }
        var bestEnd = inf, last = -1
        for j in (B - 1)..<m where f[B - 1][j] < inf {
            let c = f[B - 1][j] + seg(inner[j].center, offset, B)
            if c < bestEnd { bestEnd = c; last = j }
        }
        guard last >= 0 else { return nil }
        var picks = [Int](repeating: 0, count: B)
        var j = last
        for i in stride(from: B - 1, through: 0, by: -1) { picks[i] = j; j = back[i][j] }
        // the next sentence starts where the quiet ends; a little early, inside the quiet, so the highlight is never late
        var out = [onset]
        for p in picks {
            let s = inner[p]
            out.append(max(s.start, s.end - min(0.12, s.length / 2)))
        }
        return out
    }

    /// The old guess, kept for when there are too few pauses to match: the weights' shares of the speech's span.
    static func proportional(duration: Double, weights: [Double]) -> [Double] {
        let total = max(1, weights.reduce(0, +))
        var acc = 0.0
        return weights.map { w in defer { acc += w }; return duration * acc / total }
    }

    /// Looks for pauses at 250, 150 and 90 ms in turn and takes the first that finds enough of them.
    static func times(env: [Float], duration: Double, weights: [Double], strengths: [Double]) -> [Double] {
        guard weights.count > 1 else { return [0] }
        for gap in [0.25, 0.15, 0.09] {
            if let t = align(silences: silences(env, minGap: gap), duration: duration, weights: weights, strengths: strengths) { return t }
        }
        return proportional(duration: duration, weights: weights)
    }

    /// How long a spoken stretch should take, by its sounds: letters count one, digits are read as longer number words,
    /// Latin letters a little less, and the pause after it (a sentence's, plus a paragraph's) is counted in.
    static func weight(_ s: String, endsParagraph: Bool) -> Double {
        var w = 0.0
        for u in s.unicodeScalars {
            if CharacterSet.decimalDigits.contains(u) { w += 2.5 }
            else if u.value < 0x250, CharacterSet.letters.contains(u) { w += 0.9 }
            else if CharacterSet.letters.contains(u) { w += 1 }
        }
        return w + 4 + (endsParagraph ? 6 : 0)
    }

    // MARK: files

    /// The loudness of an audio file (AAC or WAV) and its length, or nil if it can't be read.
    static func listen(_ url: URL) -> (env: [Float], duration: Double)? {
        guard let file = try? AVAudioFile(forReading: url) else { return nil }
        let fmt = file.processingFormat
        guard file.length > 0, fmt.sampleRate > 0, let buf = AVAudioPCMBuffer(pcmFormat: fmt, frameCapacity: 48_000) else { return nil }
        var env = Envelope(rate: fmt.sampleRate)
        var frames: AVAudioFramePosition = 0
        while file.framePosition < file.length {
            do { try file.read(into: buf) } catch { break }
            if buf.frameLength == 0 { break }
            guard let ch = buf.floatChannelData else { return nil }
            env.add(ch[0], count: Int(buf.frameLength))
            frames += AVAudioFramePosition(buf.frameLength)
        }
        return (env.values, Double(frames) / fmt.sampleRate)
    }

    /// The start of each segment of a chunk's audio file, or nil when the file can't be read.
    static func times(url: URL, weights: [Double], strengths: [Double]) -> [Double]? {
        guard let l = listen(url) else { return nil }
        return times(env: l.env, duration: l.duration, weights: weights, strengths: strengths)
    }
}
