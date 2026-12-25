import AVFoundation
import AudioToolbox

/// Raises or lowers what a video sounds like without changing its speed: iOS's own unit for that stands between the
/// player and the loudspeaker.
@MainActor enum Pitch {
    private static weak var item: AVPlayerItem?
    private static var shifter: Shifter?

    /// - Parameter steps: half-steps, 0 for the natural pitch
    static func set(_ item: AVPlayerItem, _ steps: Int) {
        if item === self.item {
            shifter?.turn(steps)
            return
        }
        // The sound goes through nothing until it is asked for.
        guard steps != 0, item.status == .readyToPlay else { return }
        self.item = item
        let made = Shifter()
        made.turn(steps)
        shifter = made
        // A file names its sound. A stream does not, and what goes for all sounds together is new in iOS 27; before it Blood
        // offers no pitch.
        let file = (item.asset as? AVURLAsset)?.url.isFileURL == true
        if !file, #unavailable(iOS 27) { return }
        let track = file ? item.tracks.compactMap(\.assetTrack).first { $0.mediaType == .audio } : nil
        let how = track.map { AVMutableAudioMixInputParameters(track: $0) } ?? AVMutableAudioMixInputParameters()
        how.audioTapProcessor = made.tap(all: track == nil)
        let mix = AVMutableAudioMix()
        mix.inputParameters = [how]
        item.audioMix = mix
        check(made)
    }

    /// iOS takes the unit without a word where it does not use it, as in Apple's simulator: then the dial goes, rather than
    /// stand there and do nothing.
    private static func check(_ made: Shifter) {
        DispatchQueue.main.asyncAfter(deadline: .now() + 3) {
            MainActor.assumeIsolated {
                guard made === shifter, item != nil, !made.used else { return }
                guard Playback.it.playing else { check(made); return }
                Brain.it.tell("host", "\(Host.lacks) pitchless")
                say("iOS can't change this video's pitch.")
            }
        }
    }
}

private final class Shifter {
    private var unit: AudioUnit?
    /// Told on the main thread, heard on the sound's.
    private var cents: Float = 0, set: Float = 0
    /// How many frames late it is, how large one is, and the buffers' own list for the second step.
    private var late = 0, wide = 4
    private var rest = AudioBufferList.allocate(maximumBuffers: 8)
    /// Whether what it holds is of another place, and what the player said of the sound that came.
    private var stale = true, said: MTAudioProcessingTapFlags = 0
    private var place = 0.0
    /// Whether iOS sent any sound through it.
    private(set) var used = false
    /// The tap whose sound is being shifted, during a call for it.
    private var source: MTAudioProcessingTap?

    deinit { free(rest.unsafeMutablePointer) }

    func turn(_ steps: Int) { cents = Float(steps * 100) }

    /// - Parameter all: whether for all of an item's sounds together
    func tap(all: Bool) -> MTAudioProcessingTap? {
        var calls = MTAudioProcessingTapCallbacks(
            version: kMTAudioProcessingTapCallbacksVersion_0,
            clientInfo: Unmanaged.passRetained(self).toOpaque(),
            init: { _, info, storage in storage.pointee = info },
            finalize: { tap in Unmanaged<Shifter>.fromOpaque(MTAudioProcessingTapGetStorage(tap)).release() },
            prepare: { tap, most, format in Unmanaged<Shifter>.fromOpaque(MTAudioProcessingTapGetStorage(tap)).takeUnretainedValue().prepare(most, format) },
            unprepare: { tap in Unmanaged<Shifter>.fromOpaque(MTAudioProcessingTapGetStorage(tap)).takeUnretainedValue().unprepare() },
            process: { tap, count, _, buffers, countOut, flagsOut in
                Unmanaged<Shifter>.fromOpaque(MTAudioProcessingTapGetStorage(tap)).takeUnretainedValue().process(tap, count, buffers, countOut, flagsOut)
            })
        var made: MTAudioProcessingTap?
        let status: OSStatus
        if #available(iOS 27, *), all {
            // As the shifting unit has it, and the loudspeaker.
            let format = AVAudioFormat(standardFormatWithSampleRate: AVAudioSession.sharedInstance().sampleRate, channels: 2)
            status = MTAudioProcessingTapCreateWithPreferredFormat(kCFAllocatorDefault, &calls, kMTAudioProcessingTapCreationFlag_PostEffects, format?.formatDescription, &made)
        } else { status = MTAudioProcessingTapCreate(kCFAllocatorDefault, &calls, kMTAudioProcessingTapCreationFlag_PostEffects, &made) }
        if status != noErr { Unmanaged.passUnretained(self).release() }
        return made
    }

    private func prepare(_ most: CMItemCount, _ format: UnsafePointer<AudioStreamBasicDescription>) {
        var what = AudioComponentDescription(componentType: kAudioUnitType_FormatConverter, componentSubType: kAudioUnitSubType_NewTimePitch,
            componentManufacturer: kAudioUnitManufacturer_Apple, componentFlags: 0, componentFlagsMask: 0)
        guard let part = AudioComponentFindNext(nil, &what) else { return }
        AudioComponentInstanceNew(part, &unit)
        guard let unit else { return }
        var most = UInt32(most)
        AudioUnitSetProperty(unit, kAudioUnitProperty_MaximumFramesPerSlice, kAudioUnitScope_Global, 0, &most, 4)
        let size = UInt32(MemoryLayout<AudioStreamBasicDescription>.size)
        AudioUnitSetProperty(unit, kAudioUnitProperty_StreamFormat, kAudioUnitScope_Input, 0, format, size)
        AudioUnitSetProperty(unit, kAudioUnitProperty_StreamFormat, kAudioUnitScope_Output, 0, format, size)
        var feed = AURenderCallbackStruct(inputProc: { me, _, _, _, count, buffers in
            let me = Unmanaged<Shifter>.fromOpaque(me).takeUnretainedValue()
            guard let buffers, let source = me.source else { return kAudioUnitErr_NoConnection }
            var flags: MTAudioProcessingTapFlags = 0, got: CMItemCount = 0
            let status = MTAudioProcessingTapGetSourceAudio(source, CMItemCount(count), buffers, &flags, nil, &got)
            me.said |= flags
            if flags & kMTAudioProcessingTapFlag_StartOfStream != 0 { me.stale = true }
            // Past the end it is silent, until the unit has given all it holds.
            for b in UnsafeMutableAudioBufferListPointer(buffers) where got < CMItemCount(count) {
                if let data = b.mData { memset(data + Int(got) * me.wide, 0, (Int(count) - Int(got)) * me.wide) }
            }
            return status
        }, inputProcRefCon: Unmanaged.passUnretained(self).toOpaque())
        AudioUnitSetProperty(unit, kAudioUnitProperty_SetRenderCallback, kAudioUnitScope_Input, 0, &feed, UInt32(MemoryLayout<AURenderCallbackStruct>.size))
        guard AudioUnitInitialize(unit) == noErr else { unprepare(); return }
        var delay = 0.0, long = UInt32(MemoryLayout<Double>.size)
        AudioUnitGetProperty(unit, kAudioUnitProperty_Latency, kAudioUnitScope_Global, 0, &delay, &long)
        late = Int(delay * format.pointee.mSampleRate)
        wide = Int(format.pointee.mBytesPerFrame)
        place = 0
        set = 0
        stale = true
        used = true
    }

    private func unprepare() {
        guard let unit else { return }
        AudioUnitUninitialize(unit)
        AudioComponentInstanceDispose(unit)
        self.unit = nil
    }

    /// On the sound's own thread: nothing here waits or allocates.
    private func process(_ tap: MTAudioProcessingTap, _ count: CMItemCount, _ buffers: UnsafeMutablePointer<AudioBufferList>,
                         _ countOut: UnsafeMutablePointer<CMItemCount>, _ flagsOut: UnsafeMutablePointer<MTAudioProcessingTapFlags>) {
        guard let unit, cents != 0 else {
            stale = true
            set = 0
            MTAudioProcessingTapGetSourceAudio(tap, count, buffers, flagsOut, nil, countOut)
            return
        }
        if cents != set {
            // From the natural pitch, what it still holds is long gone.
            if set == 0 || stale { AudioUnitReset(unit, kAudioUnitScope_Global, 0) }
            set = cents
            AudioUnitSetParameter(unit, kNewTimePitchParam_Pitch, kAudioUnitScope_Global, 0, cents, 0)
        }
        source = tap
        said = 0
        var status = render(unit, count, buffers)
        if stale {
            // The first it gives is of before, and it would stay behind the picture by as much: that is left out.
            stale = false
            let all = UnsafeMutableAudioBufferListPointer(buffers)
            var left = late
            while left > 0, status == noErr, all.count <= 8 {
                let some = min(left, count), kept = (count - some) * wide
                rest.count = all.count
                for (i, b) in all.enumerated() {
                    guard let data = b.mData else { continue }
                    memmove(data, data + some * wide, kept)
                    rest[i] = AudioBuffer(mNumberChannels: b.mNumberChannels, mDataByteSize: UInt32(some * wide), mData: data + kept)
                }
                status = render(unit, some, rest.unsafeMutablePointer)
                left -= some
            }
            stale = false
        }
        source = nil
        flagsOut.pointee = said
        countOut.pointee = status == noErr ? count : 0
    }

    private func render(_ unit: AudioUnit, _ count: Int, _ buffers: UnsafeMutablePointer<AudioBufferList>) -> OSStatus {
        var time = AudioTimeStamp()
        time.mSampleTime = place
        time.mFlags = .sampleTimeValid
        var flags = AudioUnitRenderActionFlags()
        place += Double(count)
        return AudioUnitRender(unit, &flags, &time, 0, UInt32(count), buffers)
    }
}
