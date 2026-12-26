#ifndef OFFLINE_MUSIC_FD_IOSTREAM_H
#define OFFLINE_MUSIC_FD_IOSTREAM_H

#ifdef HAVE_TAGLIB2

#include <taglib/tiostream.h>
#include <taglib/tbytevector.h>
#include <sys/stat.h>
#include <unistd.h>
#include <string>

class FdIOStream : public TagLib::IOStream {
public:
    FdIOStream(int fd, const std::string &displayName)
        : m_fd(dup(fd)), m_name(displayName), m_pos(0), m_length(0) {
        if (m_fd >= 0) {
            struct stat st{};
            if (fstat(m_fd, &st) == 0 && st.st_size >= 0) {
                m_length = static_cast<TagLib::offset_t>(st.st_size);
            }
            lseek64(m_fd, 0, SEEK_SET);
        }
    }

    ~FdIOStream() override {
        if (m_fd >= 0) {
            close(m_fd);
            m_fd = -1;
        }
    }

    TagLib::FileName name() const override {
        return m_name.c_str();
    }

    TagLib::ByteVector readBlock(size_t length) override {
        if (m_fd < 0 || length == 0) {
            return {};
        }
        TagLib::ByteVector buffer(static_cast<unsigned int>(length));
        ssize_t n = pread64(m_fd, buffer.data(), length, m_pos);
        if (n <= 0) {
            return {};
        }
        m_pos += n;
        buffer.resize(static_cast<unsigned int>(n));
        return buffer;
    }

    void writeBlock(const TagLib::ByteVector &) override {
        // Read-only stream for metadata scanning
    }

    void insert(const TagLib::ByteVector &, TagLib::offset_t, size_t) override {}
    void removeBlock(TagLib::offset_t, size_t) override {}

    bool readOnly() const override {
        return true;
    }

    bool isOpen() const override {
        return m_fd >= 0;
    }

    void seek(TagLib::offset_t offset, Position p = Beginning) override {
        if (m_fd < 0) return;
        TagLib::offset_t target = 0;
        switch (p) {
            case Beginning:
                target = offset;
                break;
            case Current:
                target = m_pos + offset;
                break;
            case End:
                target = m_length + offset;
                break;
        }
        if (target < 0) target = 0;
        if (target > m_length) target = m_length;
        m_pos = target;
    }

    void clear() override {}

    TagLib::offset_t tell() const override {
        return m_pos;
    }

    TagLib::offset_t length() override {
        return m_length;
    }

    void truncate(TagLib::offset_t) override {}

private:
    int m_fd;
    std::string m_name;
    TagLib::offset_t m_pos;
    TagLib::offset_t m_length;
};

#endif // HAVE_TAGLIB2
#endif // OFFLINE_MUSIC_FD_IOSTREAM_H
