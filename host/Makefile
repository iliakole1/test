# Host build of the engine core (no Android needed).
#   make test   build + run the tests, WAVs land in host/out/
#   make bake   re-render the starter ROM packs into app/src/main/assets/roms/

CXX ?= g++
CPP := ../app/src/main/cpp
CXXFLAGS := -std=c++17 -O2 -Wall -Wextra -Wno-unused-parameter \
            -I$(CPP)/engine -I$(CPP)/third_party/nts1 -I$(CPP)/third_party/nts1/common
ENGINE := $(CPP)/engine/Synth.cpp $(CPP)/engine/Instruments.cpp $(CPP)/engine/SamplerInstrument.cpp \
          $(CPP)/engine/Sfz.cpp $(CPP)/engine/Rhythm.cpp $(CPP)/engine/Chords.cpp $(CPP)/engine/Sequencer.cpp $(CPP)/engine/Wav.cpp $(CPP)/engine/FileSource.cpp
HEADERS := $(wildcard $(CPP)/engine/*.h) $(shell find $(CPP)/third_party -name "*.h")

all: test

build/stb_vorbis.o: $(CPP)/third_party/stb/stb_vorbis.c
	@mkdir -p build
	$(CC) -O2 -w -c $< -o $@

build/tests: tests.cpp $(ENGINE) $(HEADERS) build/stb_vorbis.o
	@mkdir -p build
	$(CXX) $(CXXFLAGS) -fsanitize=address,undefined tests.cpp $(ENGINE) build/stb_vorbis.o -o $@ -lpthread

build/bake_rom: bake_rom.cpp $(ENGINE) $(HEADERS) build/stb_vorbis.o
	@mkdir -p build
	$(CXX) $(CXXFLAGS) bake_rom.cpp $(ENGINE) build/stb_vorbis.o -o $@ -lpthread

test: build/tests
	./build/tests

bake: build/bake_rom
	rm -rf $(CPP)/../assets/roms/baked-*
	./build/bake_rom

clean:
	rm -rf build out

.PHONY: all test bake clean
