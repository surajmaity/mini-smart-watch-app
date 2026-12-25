# Custom firmware on the DIZO Watch 2

> [!WARNING]
> **This is a plan, not a tested procedure.** Nobody has flashed a DIZO Watch 2 this way for this project yet, and there is no
> ready-made firmware to download here. It is pieced together from the FCC photos, DIZO's training PDF and work on another watch
> with the same chip. You can break the watch, and opening it will probably end its water resistance. Try it only on a watch you can afford to lose.

[![Video: flashing the watch, step by step](firmware/poster.jpg)](firmware/watch-flashing.mp4)

**[Watch the video](firmware/watch-flashing.mp4)** (1:47, no sound). It is a 3D animation of the nine steps below, not a recording of a real watch.
For a version you can turn and zoom, download [watch-flashing.html](firmware/watch-flashing.html) and open it in a browser (needs internet).

## Do you need it?

Not for the app: everything in it works with the watch's own firmware. Turn arrows and distances also work without flashing, through a
special watch face (Watch > Extras > Navigation test). Custom firmware would be for things the watch can't do now, such as a
navigation screen with street names or the song title on the music screen.

## What is known, and what isn't

| | |
|---|---|
| Chip | Realtek RTL8762C (DIZO's PDF names the RTL8762CK) |
| Flash | External, starts at `0x00800000`. **Size unclear:** the FCC photo looks like an 8 MB chip, the PDF says 16 MB |
| Test pads | TX, RX, RST, LOG, GND1, 3V3, CLK, DIO, on the underside of the board, about 1 mm wide |
| Download mode | Built into the chip's ROM, so it should still work with broken firmware. Used on another RTL8762CK watch, not yet tried on this one |
| Signed firmware | **Unknown.** If the chip only accepts signed firmware, a patched one will not start |
| Board version | The photos show "S24V1.2" from 2021. Yours may be newer and look different |

## What you need

- USB to serial adapter set to **3.3 V** (5 V can destroy the chip)
- Thin wire and a fine soldering iron, or spring pins (pogo pins)
- Plastic pry tool, small screwdriver, tweezers
- A computer with Python, and [rtltool](https://github.com/cyber-murmel/rtltool), installed as its README says (it also needs Realtek's MP Tool Kit)

**Battery:** it stays connected the whole time. Don't bend, pierce or heat it, and don't let its wires touch anything.

## Steps

### 1. Open the watch
Slide the straps off, turn the watch over and pry the back shell loose. Open it only halfway at first, because a short ribbon joins
the two halves. Unplug it, then lay them flat.

### 2. Take the board out
Fold the battery aside, peel off the yellow tape and undo two small screws. The test pads are on the underside, so lift the board and
turn it over. The battery and motor stay on their wires.

Read the marking on the flash chip while you are here: `64` in the name usually means 8 MB, `128` means 16 MB.

### 3. Connect three wires

| Adapter | Watch |
|---|---|
| TX | RX |
| RX | TX |
| GND | GND1 |

Leave the adapter's power pin empty. TX and RX are only about 1.3 mm apart, so check for a short. **Don't touch the big 5V pad** next to GND.

### 4. Start download mode
Join LOG to ground, then touch RST to ground for a moment. The chip now waits for the computer instead of starting the watch.

If rtltool gets no answer later, repeat this step before the next command. It can also do this itself if the adapter's DTR pin is wired to
LOG and its RTS pin to RST.

Check the connection. With `-v`, rtltool also prints the flash size it finds. Replace `PORT` with your adapter's port:

```sh
python rtltool.py -v --port PORT read_mac
```

### 5. Back up the firmware
Read the whole flash **twice**, at the size rtltool reported. The commands here are for 8 MB (8192 kiB); for 16 MB (16384 kiB) use `0x1000000`.

```sh
python rtltool.py --port PORT read_flash 0x00800000 0x800000 backup1.bin
python rtltool.py --port PORT read_flash 0x00800000 0x800000 backup2.bin
cmp backup1.bin backup2.bin && echo "Both copies match"
```

Go on only if both match and the file isn't empty or all the same byte. Keep a copy somewhere else. Nothing on the watch has changed so far.
The backup holds the maker's firmware and may hold your own data, so don't publish it.

### 6. Patch a copy
Work on a copy and never touch the backup. This is the part that still has to be worked out:

1. Split the dump into its parts and look for signatures. **If the firmware turns out to be signed, stop here.**
2. Start small, by swapping a picture for one of the same size and format, and correct the checksums. That tests the whole route with little risk.
3. Only then change code, for example in [Ghidra](https://ghidra-sre.org) (Cortex-M4, Thumb-2).

### 7. Write the patched copy
**This is the first step that changes the watch.** Don't unplug anything while it runs. rtltool erases, writes and checks block by block;
the second command checks everything once more.

```sh
python rtltool.py --port PORT write_flash 0x00800000 patched.bin
python rtltool.py --port PORT verify_flash 0x00800000 patched.bin
```

### 8. Restart the watch
Free LOG and touch RST to ground again. Then put everything back to see the screen. The street name in the video is only an example of what a patch could add.

### 9. If the screen stays dark
Take the board out, connect it again, start download mode (step 4) and write your backup:

```sh
python rtltool.py --port PORT write_flash 0x00800000 backup1.bin
```

That should bring the original firmware back.

## Sources

- [FCC filing 2AYPPDW2118](https://fccid.io/2AYPPDW2118), internal photos
- [DIZO Watch 2 training PDF](https://dyname.eu/wp-content/uploads/2022/07/DIZO-Watch-2-Training-Material-V1.0.pdf)
- [µPy FT10](https://hackaday.io/project/182205-py-ft10), another watch with the RTL8762CK, where download mode and reading the flash worked
- [rtltool](https://github.com/cyber-murmel/rtltool) and the [RTL8762C SDK](https://codeberg.org/openrtk/rtl8762c_sdk)

Tried it? Open an issue and say what happened, whether it worked or not.
