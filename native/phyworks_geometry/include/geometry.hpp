#pragma once
#include <array>
#include <cstdint>
#include <cstddef>
#include <vector>
#include <limits>

namespace phyworks {
struct Vec3 { double x, y, z; };
struct Bounds { Vec3 min, max; };
struct Ray { Vec3 start, direction; double limit; };
struct Contact {
    Vec3 position{0,0,0}, normal{0,0,0};
    double distance = std::numeric_limits<double>::infinity();
};
struct Projection {
    int32_t triangle = -1;
    double distance_squared = 0;
    std::array<double, 3> weights{0, 0, 0};
};

// Immutable local-space geometry. Instances share this data; queries allocate no triangle lists.
class Geometry {
public:
    static Geometry mesh(std::vector<float> vertices, std::vector<int32_t> indices);
    static Geometry boxes(std::vector<float> bounds);
    double exit_distance(const Ray& ray) const;
    Contact raycast(const Ray& ray) const;
    Projection project(Vec3 point, Vec3 preferred_normal) const;
    size_t primitives() const { return order_.size(); }
    size_t nodes() const { return nodes_.size(); }
private:
    struct Node { Bounds bounds; uint32_t begin, count, left, right; };
    bool boxes_ = false;
    std::vector<float> vertices_;
    std::vector<int32_t> indices_;
    std::vector<Bounds> bounds_;
    std::vector<uint32_t> order_;
    std::vector<Node> nodes_;
    uint32_t build(uint32_t begin, uint32_t count);
    double mesh_exit(uint32_t node, const Ray& ray, double best) const;
    void mesh_raycast(uint32_t node, const Ray& ray, Contact& best) const;
    void box_intervals(uint32_t node, const Ray& ray, std::vector<std::array<double, 2>>& intervals) const;
    void nearest(uint32_t node, Vec3 point, Vec3 normal, Projection& best, double& alignment) const;
};
}
